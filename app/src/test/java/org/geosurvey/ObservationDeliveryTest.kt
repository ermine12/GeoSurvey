package org.geosurvey

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.*

class ObservationDeliveryTest {
    @Test fun saturationWaitsWithoutDroppingAndKeepsOrder() {
        val writer=Executors.newSingleThreadExecutor();val producer=Executors.newSingleThreadExecutor()
        val hold=CountDownLatch(1);val started=CountDownLatch(1)
        val result=java.util.Collections.synchronizedList(mutableListOf<Int>())
        try {
            val delivery=ObservationDelivery(writer,1)
            delivery.submit { started.countDown();hold.await();result.add(1) }
            assertTrue(started.await(3,TimeUnit.SECONDS))
            val second=producer.submit { delivery.submit { result.add(2) } }
            try { second.get(100,TimeUnit.MILLISECONDS);fail("Must wait at capacity") } catch(expected:TimeoutException) {}
            hold.countDown();second.get(3,TimeUnit.SECONDS)
            writer.submit {}.get(3,TimeUnit.SECONDS)
            assertEquals(listOf(1,2),result)
        } finally { hold.countDown();producer.shutdownNow();writer.shutdownNow() }
    }
}
