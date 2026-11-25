package com.switchnest.android
import org.junit.Test
import org.junit.Assert.assertEquals
class FolderSizeRegressionTest {
    private fun node(name:String,size:Long,dir:Boolean=false)=FolderTransfer.Node(BrowserEntry(name,dir,size),listOf(name))
    @Test fun sumsFilesOnly() { assertEquals(15L,FolderTransfer.totalBytes(listOf(node("folder",99,true),node("a",5),node("b",10)))) }
    @Test fun unknownSize() { assertEquals(-1L,FolderTransfer.totalBytes(listOf(node("a",-1)))) }
    @Test fun overflowIsUnknown() { assertEquals(-1L,FolderTransfer.totalBytes(listOf(node("a",Long.MAX_VALUE),node("b",1)))) }
    @Test fun emptyFolder() { assertEquals(0L,FolderTransfer.totalBytes(listOf(node("folder",-1,true)))) }
}
