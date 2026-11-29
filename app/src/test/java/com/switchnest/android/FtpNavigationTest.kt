package com.switchnest.android
import org.junit.Test
import org.junit.Assert.*
class FtpNavigationTest {
 @Test fun navigation() {
  assertEquals("/switch",FtpBrowser.childPath("/","switch"))
  assertEquals("/switch/apps",FtpBrowser.childPath("/switch","apps"))
  assertEquals("/switch",FtpBrowser.parentPath("/switch/apps"))
  assertEquals("/",FtpBrowser.parentPath("/switch"))
  assertEquals("/",FtpBrowser.parentPath("/"))
  assertTrue(FtpBrowser.validPath(FtpBrowser.childPath("/","folder with spaces")))
  assertFalse(FtpBrowser.validPath("/switch/"))
  assertTrue(runCatching { FtpBrowser.childPath("/","..") }.isFailure)
 }
}
