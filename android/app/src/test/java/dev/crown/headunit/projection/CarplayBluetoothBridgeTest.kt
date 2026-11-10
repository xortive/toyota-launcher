package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class CarplayBluetoothBridgeTest {
    private class Fixture {
        val io=mutableListOf<()->Unit>(); val writes=mutableListOf<()->Unit>(); val callbacks=mutableListOf<()->Unit>()
        val trace=mutableListOf<String>(); var owns=true; var duringConnect:()->Unit={}; var reads=0; var writeCount=0; var closed=0
        var connectFails=false; var writeFails=false
        val bridge=CarplayBluetoothBridge({ object:CarplayBluetoothBridge.Channel {
            override fun connect() { duringConnect(); if(connectFails)throw SecurityException("phone identifier") }
            override fun read(buffer:ByteArray):Int { if(reads++>0)return -1; buffer[0]=7; buffer[1]=8; return 2 }
            override fun write(bytes:ByteArray) { if(writeFails)throw IllegalStateException("phone identifier"); writeCount++ }
            override fun close() { closed++ }
        } },{ io.add(it) },{ writes.add(it) },{ callbacks.add(it) },{ owns },
            { id,state->trace.add("$id:$state") },{ id,bytes->trace.add("$id:data:${bytes.joinToString()}") },{ id,error->trace.add("$id:$error") })
        fun flush() { while(callbacks.isNotEmpty())callbacks.removeAt(0)() }
    }
    @Test fun exactReadLengthAndNativeStateOrderArePreserved() {
        val f=Fixture(); f.bridge.open(10); f.io.removeAt(0)(); f.flush()
        assertEquals(listOf("10:SV","10:data:7, 8","10:SS"),f.trace); assertEquals(1,f.closed)
    }
    @Test fun cancellationDuringConnectClosesSocketAndSuppressesLateSuccess() {
        val f=Fixture(); f.duringConnect={ f.bridge.close(10) }; f.bridge.open(10); f.io.removeAt(0)(); f.flush()
        assertFalse(f.trace.any { it.endsWith(":SV") || it.contains(":data:") }); assertTrue(f.closed>=1)
        assertEquals(listOf("10:SS"),f.trace)
    }
    @Test fun callbacksQueuedByRetiredAttemptCannotPublishDataOrConnected() {
        val f=Fixture(); f.bridge.open(10); f.io.removeAt(0)(); f.bridge.open(11); f.flush(); assertTrue(f.trace.isEmpty())
    }
    @Test fun ownershipLossBeforeIoCreatesNoResource() {
        val f=Fixture(); f.bridge.open(10); f.owns=false; f.io.removeAt(0)(); f.flush(); assertEquals(0,f.closed); assertTrue(f.trace.isEmpty())
    }
    @Test fun queuedWriteCanceledBeforeExecutionNeverWrites() {
        val f=Fixture(); f.duringConnect={ f.bridge.write(10,byteArrayOf(1)); f.bridge.close(10) }
        f.bridge.open(10); f.io.removeAt(0)(); f.writes.removeAt(0)(); assertEquals(0,f.writeCount)
    }
    @Test fun failuresDoNotExposeDeviceDetails() {
        val f=Fixture(); f.connectFails=true; f.bridge.open(10); f.io.removeAt(0)(); f.flush()
        assertEquals(listOf("10:CarPlay Bluetooth connect failed (SecurityException)"),f.trace)
    }
    @Test fun factoryUuidAndTransportChoiceAreNotGenericSpp() {
        assertTrue(CarplayBluetoothPolicy.internal(0)); assertFalse(CarplayBluetoothPolicy.internal(8))
        assertTrue(CarplayBluetoothPolicy.supports(listOf(CarplayBluetoothPolicy.UUID)))
        assertTrue(CarplayBluetoothPolicy.supports(listOf(CarplayBluetoothPolicy.ALTERNATE_UUID)))
        assertFalse(CarplayBluetoothPolicy.supports(listOf("00001101-0000-1000-8000-00805f9b34fb")))
        assertEquals(listOf("IB","US","UU00000000DECAFADEDECADEAFDECACAFE","UE"),CarplayBluetoothPolicy.advertisement(listOf(CarplayBluetoothPolicy.UUID)))
        assertTrue(CarplayBluetoothPolicy.advertisement(listOf("00001101-0000-1000-8000-00805f9b34fb")).isEmpty())
    }
    @Test fun externalCutAndMultiDeviceReleaseMatchFactoryModuleCommands() {
        assertNull(CarplayBluetoothPolicy.cut(true,false,null,0,false))
        assertEquals(CarplayBluetoothPolicy.CutCommand(13,listOf(1),null),CarplayBluetoothPolicy.cut(true,false,null,1,false))
        assertEquals(CarplayBluetoothPolicy.CutCommand(13,listOf(1),listOf("AABBCCDDEEFF")),CarplayBluetoothPolicy.cut(true,true,"AA:BB:CC:DD:EE:FF",1,false))
        assertEquals(CarplayBluetoothPolicy.CutCommand(13,listOf(0),null),CarplayBluetoothPolicy.cut(false,false,null,0,true))
        assertEquals(CarplayBluetoothPolicy.CutCommand(24,null,listOf("")),CarplayBluetoothPolicy.cut(false,true,"AA:BB:CC:DD:EE:FF",0,true))
    }
}
