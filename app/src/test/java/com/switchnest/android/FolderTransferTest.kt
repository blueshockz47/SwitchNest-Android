package com.switchnest.android
import org.junit.Test
import org.junit.Assert.*
class FolderTransferTest {
 @Test fun nestedAndEmpty() {
  val root=BrowserEntry("root",true,0)
  val nodes=FolderTransfer.plan(root,{ e,_ -> if(e==root) listOf(BrowserEntry("empty",true,0),BrowserEntry("file",false,12)) else emptyList() },{})
  assertEquals(listOf("root","root/empty","root/file"),nodes.map { it.parts.joinToString("/") })
 }
 @Test fun rejectsCollision() {
  assertTrue(runCatching { FolderTransfer.plan(BrowserEntry("root",true,0),{_,_->listOf(BrowserEntry("a",false,1),BrowserEntry("A",false,1))},{}) }.isFailure)
 }
 @Test fun rejectsTraversal() {
  assertTrue(runCatching { FolderTransfer.plan(BrowserEntry("..",true,0),{_,_->emptyList()},{}) }.isFailure)
 }
 @Test fun cancellation() {
  assertTrue(runCatching { FolderTransfer.plan(BrowserEntry("root",true,0),{_,_->emptyList()},{error("Cancelled")}) }.isFailure)
 }
}
