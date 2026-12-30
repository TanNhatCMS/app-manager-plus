package com.app.manager.core.common

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import java.util.zip.ZipFile

/**
 * Morphe's SharedExtensionPatch replaces Utils.getPatchesReleaseVersion() with the bundle
 * manifest Version at patch time. Read that exact constant statically; never execute APK code.
 */
object InstalledPatchReader {
    private const val MORPHE_UTILS = "Lapp/morphe/extension/shared/Utils;"
    private val dexName = Regex("classes(?:[0-9]+)?\\.dex")
    private val version = Regex("v?\\d+\\.\\d+\\.\\d+(?:[-+][0-9A-Za-z.-]+)?")
    private const val MAX_DEX_BYTES = 64L * 1024 * 1024

    fun read(apkPaths: List<String>): String? {
        for (path in apkPaths) {
            val result = runCatching {
                ZipFile(File(path)).use { zip ->
                    zip.entries().asSequence()
                        .filter { !it.isDirectory && dexName.matches(it.name) && it.size in 1L..MAX_DEX_BYTES }
                        .sortedByDescending { it.name.removePrefix("classes").removeSuffix(".dex").toIntOrNull() ?: 1 }
                        .firstNotNullOfOrNull { entry ->
                            runCatching {
                                zip.getInputStream(entry).buffered().use { input ->
                                    readDex(DexBackedDexFile.fromInputStream(null, input))
                                }
                            }.getOrNull()
                        }
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    private fun readDex(dex: DexBackedDexFile): String? {
        val clazz = dex.classes.firstOrNull { it.type == MORPHE_UTILS } ?: return null
        val method = clazz.methods.firstOrNull {
            it.name == "getPatchesReleaseVersion" &&
                it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;"
        } ?: return null
        val instructions = method.implementation?.instructions
            ?.filter { it.opcode != Opcode.NOP } ?: return null
        val constant = instructions.getOrNull(0) ?: return null
        val ret = instructions.getOrNull(1) ?: return null
        if (constant.opcode != Opcode.CONST_STRING && constant.opcode != Opcode.CONST_STRING_JUMBO) return null
        if (ret.opcode != Opcode.RETURN_OBJECT ||
            (constant as? OneRegisterInstruction)?.registerA != (ret as? OneRegisterInstruction)?.registerA) return null
        val value = ((constant as? ReferenceInstruction)?.reference as? StringReference)?.string ?: return null
        return value.takeIf { version.matches(it) }?.removePrefix("v")
    }
}
