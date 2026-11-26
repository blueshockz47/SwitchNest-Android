package com.switchnest.android
import org.junit.Test
import org.junit.Assert.assertEquals
class TransferBatchPolicyTest {
    private fun item(size:Long,folder:Boolean=false)=QueueItem(BrowserEntry("test",folder,size),true)
    @Test fun knownSizes() { assertEquals(30L,TransferBatchPolicy.totalBytes(listOf(item(10),item(20)))) }
    @Test fun unknownSize() { assertEquals(-1L,TransferBatchPolicy.totalBytes(listOf(item(10),item(-1)))) }
    @Test fun folderSizeUnknown() { assertEquals(-1L,TransferBatchPolicy.totalBytes(listOf(item(0,true)))) }
    @Test fun overflow() { assertEquals(-1L,TransferBatchPolicy.totalBytes(listOf(item(Long.MAX_VALUE),item(1)))) }
    @Test fun emptyBatch() { assertEquals(0L,TransferBatchPolicy.totalBytes(emptyList())) }
    @Test fun retryOnlyFailedFiles() {
        val failed=item(10);val completed=item(20);val folder=item(0,true)
        assertEquals(listOf(failed),TransferBatchPolicy.retryable(listOf(QueueResult(failed,false,"Failed"),QueueResult(completed,true,"Completed"),QueueResult(folder,false,"Partial"))))
    }
}
