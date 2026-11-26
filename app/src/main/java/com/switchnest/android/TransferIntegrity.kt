package com.switchnest.android
object TransferIntegrity {
    fun matches(expected:Long, actual:Long):Boolean = actual>=0 && (expected == -1L || expected == actual)
}
