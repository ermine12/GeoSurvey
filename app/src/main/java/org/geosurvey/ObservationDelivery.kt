package org.geosurvey

import java.util.concurrent.Executor
import java.util.concurrent.Semaphore

/** Bounded admitted callback batches; at capacity the acquisition thread waits rather
 * than dropping observations. Provider batch size and Android's queue are outside this bound. */
internal class ObservationDelivery(private val writer: Executor, capacity: Int = 32) {
    private val slots=Semaphore(capacity,true)
    fun submit(action: ()->Unit) {
        slots.acquireUninterruptibly()
        try { writer.execute { try { action() } finally { slots.release() } } }
        catch(e: RuntimeException) { slots.release();throw e }
    }
}
interface RecordingSubscription {
    fun start(mode: PositionMode)
    fun close()
}
internal typealias RecordingInputFactory = (android.content.Context, android.os.Handler,
    (String,List<android.location.Location>)->Unit, (String,String)->Unit,
    (String,String)->Unit, (String,String)->Unit)->RecordingSubscription
