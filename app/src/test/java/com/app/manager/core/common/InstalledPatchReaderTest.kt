package com.app.manager.core.common

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class InstalledPatchReaderTest {
    private fun dex(owner: String, version: String): ByteArray {
        val implementation = ImmutableMethodImplementation(1, listOf(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(version)),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)
        ), emptyList(), emptyList())
        val method = ImmutableMethod(owner, "getPatchesReleaseVersion", emptyList(),
            "Ljava/lang/String;", 0x9, emptySet(), emptySet(), implementation)
        val clazz = ImmutableClassDef(owner, 0x1, "Ljava/lang/Object;",
            emptyList(), null, emptySet(), emptyList(), listOf(method))
        val store = MemoryDataStore()
        DexPool.writeTo(store, ImmutableDexFile(Opcodes.getDefault(), listOf(clazz)))
        return store.data
    }

    private fun apk(vararg entries: Pair<String, ByteArray>): File {
        val file = File.createTempFile("installed-patch", ".apk")
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test fun readsRealMethodFromMultidexApk() {
        val file = apk("classes.dex" to dex("Lexample/Decoy;", "9.9.9"),
            "classes2.dex" to dex("Lapp/morphe/extension/shared/Utils;", "2.9.0-dev.6"))
        try {
            assertEquals("2.9.0-dev.6", InstalledPatchReader.read(listOf(file.path)))
        } finally { file.delete() }
    }

    @Test fun ignoresUnrelatedConstantsAndUnknownValues() {
        val file = apk("classes.dex" to dex("Lexample/Decoy;", "9.9.9"),
            "classes2.dex" to dex("Lapp/morphe/extension/shared/Utils;", "Unknown"))
        try {
            assertNull(InstalledPatchReader.read(listOf(file.path)))
        } finally { file.delete() }
    }
}
