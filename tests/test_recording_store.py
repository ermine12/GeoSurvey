"""Run after assembling debug so the actual Room migration is available."""
import json
import re
import sqlite3
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
from evaluate_recordings import reports, coverage, SECOND


class WalkStoreTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.execute("PRAGMA foreign_keys=ON")
        schema = ROOT / "app/schemas/org.geosurvey.SurveyDatabase/1.json"
        for entity in json.loads(schema.read_text(encoding="utf-8-sig"))["database"]["entities"]:
            for definition in [entity, *entity["indices"]]:
                self.db.execute(definition["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
        self.db.execute("INSERT INTO ProbeRun VALUES (1,0,'pid','inventory','build','Completed','1 saved','seen','seen',0)")
        self.db.execute("""INSERT INTO ProbeFix(runId,receiptNs,fixNs,utcMs,latitude,longitude,mock,platformParcel)
                           VALUES(1,6,5,4,9.4,42.0,0,x'010203')""")
        migration = next((ROOT / "app/build/generated").rglob("SurveyDatabase_AutoMigration_1_2_Impl.java"))
        statements = re.findall(r'db\.execSQL\(("(?:[^"\\]|\\.)*")\);', migration.read_text())
        self.assertTrue(statements)
        for statement in statements:
            self.db.execute(json.loads(statement))
        self.db.commit()

    def test_migrated_payload_and_absence(self):
        self.assertEqual(self.db.execute("SELECT platformParcel,reportedRadiusM,utcMs FROM ProbeFix").fetchone(),
                         (bytes([1,2,3]), None, 4))
        self.assertEqual(list(self.db.execute("PRAGMA foreign_key_check")), [])

    def test_coverage_counts_gaps_and_avoids_double_counting(self):
        self.assertEqual(coverage(0, 10*SECOND, [(SECOND,SECOND), (2*SECOND,2*SECOND)]), .6)
        self.assertEqual(coverage(0, 10*SECOND, []), 0)
        self.assertIsNone(coverage(0, None, []))

    def test_separate_estimates_and_no_fix_comparison(self):
        self.db.execute("""INSERT INTO Walk VALUES(1,'BOTH','Stopped',1,0,'fixture','build',0,0,'test mark',0)""")
        for source in ("GPS","FUSED"):
            self.db.execute("""INSERT INTO TrackStream(walkId,segment,source,startNs,status,committed,failed,
                             maxFreshGapNs,freshCount,controlSamples,sumSquaredError)
                             VALUES(1,1,?,0,'Listening',0,0,0,0,0,0)""", (source,))
        self.db.execute("""INSERT INTO WalkEvent VALUES(1,1,1,0,0,'Connectivity','No active network')""")
        self.db.execute("""INSERT INTO WalkEvent VALUES(2,1,1,0,10000000000,'Stopped','User action')""")
        self.db.execute("""INSERT INTO WalkFix(streamId,flags,fresh,network,controlErrorM,receiptNs,fixNs,
                          utcMs,provider,latitude,longitude,mock,platformParcel)
                          VALUES(1,'',1,'No active network',3,1000000000,1000000000,0,'gps',0,0,0,x'01')""")
        self.db.execute("""UPDATE TrackStream SET committed=1,freshCount=1,firstFreshReceiptNs=1000000000
                           WHERE source='GPS'""")
        result = {r["source"]: r for r in reports(self.db)}
        self.assertEqual(result["GPS"]["fresh_time_fraction"], .5)
        self.assertEqual(result["GPS"]["horizontal_rmse_m"], 3)
        self.assertEqual(result["FUSED"]["fresh_time_fraction"], 0)
        self.assertIsNone(result["FUSED"]["horizontal_rmse_m"])
        self.assertIsNone(result["FUSED"]["first_fresh_s"])

    def test_additive_field_migration_preserves_previous_survey(self):
        self.db.execute("""INSERT INTO Walk VALUES(1,'GPS','Stopped',1,0,'fixture','build',NULL,NULL,NULL,0)""")
        migration = next((ROOT / "app/build/generated").rglob("SurveyDatabase_AutoMigration_2_3_Impl.java"))
        statements = re.findall(r'db\.execSQL\(("(?:[^"\\]|\\.)*")\);', migration.read_text())
        self.assertTrue(statements)
        for statement in statements:
            self.db.execute(json.loads(statement))
        self.db.execute("""INSERT INTO FieldMark(walkId,segment,kind,createdMs,createdNs,needsRevisit)
                           VALUES(1,1,'Entrance',1,1,1)""")
        self.db.execute("""INSERT INTO Place(name,category,notes,createdMs,walkId,provisional,needsRevisit)
                           VALUES('በር አንድ','Gate','',1,1,1,1)""")
        self.assertEqual(self.db.execute("SELECT mode FROM Walk").fetchone()[0], "GPS")
        self.assertEqual(self.db.execute("SELECT latitude FROM FieldMark").fetchone()[0], None)
        self.assertEqual(self.db.execute("SELECT name FROM Place").fetchone()[0], "በር አንድ")
        self.assertEqual(list(self.db.execute("PRAGMA foreign_key_check")), [])

    def test_walking_migration_preserves_v3_data_and_adds_only_metadata(self):
        self.test_additive_field_migration_preserves_previous_survey()
        self.db.execute("""INSERT INTO TrackStream(walkId,segment,source,startNs,status,committed,failed,
                            maxFreshGapNs,freshCount,controlSamples,sumSquaredError)
                            VALUES(1,1,'GPS',0,'Listening',2,0,0,0,0,0)""")
        for flags in ('', 'DUPLICATE,STALE'):
            self.db.execute("""INSERT INTO WalkFix(streamId,flags,fresh,network,receiptNs,fixNs,
                              utcMs,provider,latitude,longitude,mock,platformParcel)
                              VALUES(1,?,0,'No active network',2,1,0,'gps',9.4,42,0,x'010203')""", (flags,))
        tables=[r[0] for r in self.db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")]
        before={name:list(self.db.execute('SELECT * FROM "'+name+'"')) for name in tables}
        migration=next((ROOT / "app/build/generated").rglob("SurveyDatabase_AutoMigration_3_4_Impl.java"))
        statements=re.findall(r'db\.execSQL\(("(?:[^"\\]|\\.)*")\);',migration.read_text())
        self.assertTrue(statements)
        for statement in statements:
            self.db.execute(json.loads(statement))
        for name in tables:
            self.assertEqual(before[name],list(self.db.execute('SELECT * FROM "'+name+'"')))
        for name in ("WalkingLeg","PathSection","ReviewFlag"):
            self.assertEqual(self.db.execute('SELECT COUNT(*) FROM "'+name+'"').fetchone()[0],0)
        self.assertEqual(list(self.db.execute("PRAGMA foreign_key_check")),[])

if __name__ == "__main__":
    unittest.main()
