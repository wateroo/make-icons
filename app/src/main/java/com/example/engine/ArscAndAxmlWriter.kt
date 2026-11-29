package com.example.engine

import com.example.data.local.BindingRuleEntity
import com.example.data.local.ProjectEntity
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates compliant Android Binary XML (AXML) and Binary Resource Table (resources.arsc)
 * for exported Icon Pack APKs (API 24-36 / Android 14+ compatible).
 */
object ArscAndAxmlWriter {

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

    data class BuiltPackResources(
        val manifestAxml: ByteArray,
        val resourcesArsc: ByteArray,
        val appfilterTextXml: String,
        val drawableTextXml: String,
        val iconPackTextXml: String,
        val appfilterAxml: ByteArray,
        val drawableAxml: ByteArray,
        val iconPackAxml: ByteArray
    )

    fun buildAll(
        project: ProjectEntity,
        sanitizedIcons: List<SanitizedIconEntry>,
        bindings: List<BindingRuleEntity>
    ): BuiltPackResources {
        val iconNames = sanitizedIcons.map { it.safeResName }
        val iconIdToName = sanitizedIcons.associate { it.icon.iconId to it.safeResName }

        // Drawable entries: iconback, iconmask, iconupon + all sanitized icons
        val drawableNames = listOf("iconback", "iconmask", "iconupon") + iconNames

        val appNameResId = 0x7F020000
        val appIconResId = if (iconNames.isNotEmpty()) 0x7F010003 else 0x7F010000

        val appfilterXml = buildAppFilterXml(bindings, iconIdToName)
        val drawableXml = buildDrawableXml(iconNames)
        val iconPackXml = buildIconPackXml(iconNames)

        val manifestAxml = buildManifestAxml(project, appNameResId, appIconResId)
        val arsc = buildResourcesArsc(project.name, drawableNames)
        val appfilterAxml = buildAppFilterAxml(bindings, iconIdToName)
        val drawableAxml = buildDrawableListAxml(iconNames)
        val iconPackAxml = buildIconPackAxml(iconNames)

        return BuiltPackResources(
            manifestAxml = manifestAxml,
            resourcesArsc = arsc,
            appfilterTextXml = appfilterXml,
            drawableTextXml = drawableXml,
            iconPackTextXml = iconPackXml,
            appfilterAxml = appfilterAxml,
            drawableAxml = drawableAxml,
            iconPackAxml = iconPackAxml
        )
    }

    fun buildAppFilterXml(
        bindings: List<BindingRuleEntity>,
        iconIdToName: Map<String, String>
    ): String = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        appendLine("<resources>")
        appendLine("""    <iconback img1="iconback" />""")
        appendLine("""    <iconmask img1="iconmask" />""")
        appendLine("""    <iconupon img1="iconupon" />""")
        appendLine("""    <scale factor="0.78" />""")
        for (rule in bindings) {
            val resName = iconIdToName[rule.iconId] ?: continue
            val comp = escapeXml(rule.componentInfo)
            if (rule.isDynamicCalendar) {
                appendLine("""    <calendar component="$comp" prefix="$resName" />""")
            } else {
                appendLine("""    <item component="$comp" drawable="$resName" />""")
            }
        }
        appendLine("</resources>")
    }

    fun buildDrawableXml(iconNames: List<String>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        appendLine("<resources>")
        appendLine("""    <version>1</version>""")
        appendLine("""    <category title="All Icons" />""")
        for (name in iconNames) {
            appendLine("""    <item drawable="$name" />""")
        }
        appendLine("</resources>")
    }

    fun buildIconPackXml(iconNames: List<String>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        appendLine("<resources>")
        appendLine("""    <string-array name="icon_pack">""")
        for (name in iconNames) {
            appendLine("""        <item>$name</item>""")
        }
        appendLine("""    </string-array>""")
        appendLine("</resources>")
    }

    private fun buildManifestAxml(
        project: ProjectEntity,
        appNameResId: Int,
        appIconResId: Int
    ): ByteArray {
        val builder = AxmlBuilder()
        // Android attr resource IDs
        val attrTheme = 0x01010000
        val attrLabel = 0x01010001
        val attrIcon = 0x01010002
        val attrName = 0x01010003
        val attrExported = 0x01010010
        val attrAllowBackup = 0x01010280
        val attrVersionCode = 0x0101021B
        val attrVersionName = 0x0101021C
        val attrMinSdk = 0x0101020C
        val attrTargetSdk = 0x01010270
        val attrCompileSdk = 0x01010572

        builder.registerAttr("theme", attrTheme)
        builder.registerAttr("label", attrLabel)
        builder.registerAttr("icon", attrIcon)
        builder.registerAttr("name", attrName)
        builder.registerAttr("exported", attrExported)
        builder.registerAttr("allowBackup", attrAllowBackup)
        builder.registerAttr("versionCode", attrVersionCode)
        builder.registerAttr("versionName", attrVersionName)
        builder.registerAttr("minSdkVersion", attrMinSdk)
        builder.registerAttr("targetSdkVersion", attrTargetSdk)
        builder.registerAttr("compileSdkVersion", attrCompileSdk)

        val root = AxmlNode("manifest", listOf(
            AxmlAttr(ANDROID_NS, "versionCode", attrVersionCode, TYPE_INT_DEC, project.versionCode),
            AxmlAttr(ANDROID_NS, "versionName", attrVersionName, TYPE_STRING, project.versionName),
            AxmlAttr(ANDROID_NS, "compileSdkVersion", attrCompileSdk, TYPE_INT_DEC, 35),
            AxmlAttr(null, "package", 0, TYPE_STRING, project.packageName)
        ), children = listOf(
            AxmlNode("uses-sdk", listOf(
                AxmlAttr(ANDROID_NS, "minSdkVersion", attrMinSdk, TYPE_INT_DEC, 24),
                AxmlAttr(ANDROID_NS, "targetSdkVersion", attrTargetSdk, TYPE_INT_DEC, 35)
            )),
            AxmlNode("application", listOf(
                AxmlAttr(ANDROID_NS, "label", attrLabel, TYPE_REFERENCE, appNameResId),
                AxmlAttr(ANDROID_NS, "icon", attrIcon, TYPE_REFERENCE, appIconResId),
                AxmlAttr(ANDROID_NS, "allowBackup", attrAllowBackup, TYPE_INT_BOOLEAN, -1)
            ), children = listOf(
                AxmlNode("activity", listOf(
                    AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "android.app.Activity"),
                    AxmlAttr(ANDROID_NS, "label", attrLabel, TYPE_REFERENCE, appNameResId),
                    AxmlAttr(ANDROID_NS, "theme", attrTheme, TYPE_REFERENCE, 0x01030128),
                    AxmlAttr(ANDROID_NS, "exported", attrExported, TYPE_INT_BOOLEAN, -1)
                ), children = listOf(
                    AxmlNode("intent-filter", emptyList(), children = listOf(
                        AxmlNode("action", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "android.intent.action.MAIN"))),
                        AxmlNode("category", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "android.intent.category.LAUNCHER"))),
                        AxmlNode("action", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "com.novalauncher.THEME"))),
                        AxmlNode("action", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "org.adw.launcher.THEMES"))),
                        AxmlNode("action", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "com.anddoes.launcher.THEME"))),
                        AxmlNode("action", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "com.teslacoilsw.launcher.THEME"))),
                        AxmlNode("action", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "me.craft.iconpack"))),
                        AxmlNode("category", listOf(AxmlAttr(ANDROID_NS, "name", attrName, TYPE_STRING, "android.intent.category.DEFAULT")))
                    ))
                ))
            ))
        ))

        return builder.encode(root, useAndroidNs = true)
    }

    private fun buildAppFilterAxml(
        bindings: List<BindingRuleEntity>,
        iconIdToName: Map<String, String>
    ): ByteArray {
        val children = mutableListOf<AxmlNode>()
        children.add(AxmlNode("iconback", listOf(AxmlAttr(null, "img1", 0, TYPE_STRING, "iconback"))))
        children.add(AxmlNode("iconmask", listOf(AxmlAttr(null, "img1", 0, TYPE_STRING, "iconmask"))))
        children.add(AxmlNode("iconupon", listOf(AxmlAttr(null, "img1", 0, TYPE_STRING, "iconupon"))))
        children.add(AxmlNode("scale", listOf(AxmlAttr(null, "factor", 0, TYPE_STRING, "0.78"))))
        for (rule in bindings) {
            val resName = iconIdToName[rule.iconId] ?: continue
            if (rule.isDynamicCalendar) {
                children.add(
                    AxmlNode(
                        "calendar",
                        listOf(
                            AxmlAttr(null, "component", 0, TYPE_STRING, rule.componentInfo),
                            AxmlAttr(null, "prefix", 0, TYPE_STRING, resName)
                        )
                    )
                )
            } else {
                children.add(
                    AxmlNode(
                        "item",
                        listOf(
                            AxmlAttr(null, "component", 0, TYPE_STRING, rule.componentInfo),
                            AxmlAttr(null, "drawable", 0, TYPE_STRING, resName)
                        )
                    )
                )
            }
        }
        return AxmlBuilder().encode(AxmlNode("resources", emptyList(), children), useAndroidNs = false)
    }

    private fun buildDrawableListAxml(iconNames: List<String>): ByteArray {
        val children = mutableListOf<AxmlNode>()
        children.add(AxmlNode("category", listOf(AxmlAttr(null, "title", 0, TYPE_STRING, "All Icons"))))
        for (name in iconNames) {
            children.add(AxmlNode("item", listOf(AxmlAttr(null, "drawable", 0, TYPE_STRING, name))))
        }
        return AxmlBuilder().encode(AxmlNode("resources", emptyList(), children), useAndroidNs = false)
    }

    private fun buildIconPackAxml(iconNames: List<String>): ByteArray {
        val items = iconNames.map { AxmlNode("item", emptyList(), text = it) }
        val arrayNode = AxmlNode("string-array", listOf(AxmlAttr(null, "name", 0, TYPE_STRING, "icon_pack")), children = items)
        return AxmlBuilder().encode(AxmlNode("resources", emptyList(), listOf(arrayNode)), useAndroidNs = false)
    }

    private fun buildResourcesArsc(appName: String, drawableNames: List<String>): ByteArray {
        val globalStrings = mutableListOf<String>()
        val drawablePathsIdx = drawableNames.map { name ->
            globalStrings.add("res/drawable-nodpi/$name.png")
            globalStrings.size - 1
        }
        val appNameIdx = globalStrings.size.also { globalStrings.add(appName) }
        val xmlNames = listOf("appfilter", "drawable", "icon_pack")
        val xmlPathsIdx = xmlNames.map { name ->
            globalStrings.add("res/xml/$name.xml")
            globalStrings.size - 1
        }

        val globalPoolBytes = encodeStringPool(globalStrings, utf8 = true)
        val typeStringsPool = encodeStringPool(listOf("drawable", "string", "xml"), utf8 = true)
        val keyStrings = drawableNames + listOf("app_name") + xmlNames
        val keyStringsPool = encodeStringPool(keyStrings, utf8 = true)

        val drawableSpec = buildTypeSpecChunk(typeId = 1, count = drawableNames.size)
        val drawableType = buildTypeChunk(
            typeId = 1,
            keyStartIndex = 0,
            values = drawablePathsIdx.map { strIdx -> TYPE_STRING to strIdx }
        )

        val stringSpec = buildTypeSpecChunk(typeId = 2, count = 1)
        val stringType = buildTypeChunk(
            typeId = 2,
            keyStartIndex = drawableNames.size,
            values = listOf(TYPE_STRING to appNameIdx)
        )

        val xmlSpec = buildTypeSpecChunk(typeId = 3, count = xmlNames.size)
        val xmlType = buildTypeChunk(
            typeId = 3,
            keyStartIndex = drawableNames.size + 1,
            values = xmlPathsIdx.map { strIdx -> TYPE_STRING to strIdx }
        )

        val pkgHeaderSize = 288
        val pkgBody = ByteArrayOutputStream().apply {
            write(typeStringsPool)
            write(keyStringsPool)
            write(drawableSpec)
            write(drawableType)
            write(stringSpec)
            write(stringType)
            write(xmlSpec)
            write(xmlType)
        }.toByteArray()

        val pkgChunkSize = pkgHeaderSize + pkgBody.size
        val pkgHeader = ByteBuffer.allocate(pkgHeaderSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0200.toShort()) // RES_TABLE_PACKAGE_TYPE
            putShort(pkgHeaderSize.toShort())
            putInt(pkgChunkSize)
            putInt(0x7F) // packageId
            val nameBytes = "com.iconcraft.pack".toByteArray(Charsets.UTF_16LE)
            val padded = ByteArray(256)
            System.arraycopy(nameBytes, 0, padded, 0, minOf(nameBytes.size, 254))
            put(padded)
            putInt(pkgHeaderSize) // typeStrings offset from pkg header
            putInt(3) // lastPublicType
            putInt(pkgHeaderSize + typeStringsPool.size) // keyStrings offset
            putInt(keyStrings.size) // lastPublicKey
            putInt(0) // typeIdOffset
        }.array()

        val tableHeaderSize = 12
        val totalTableSize = tableHeaderSize + globalPoolBytes.size + pkgChunkSize
        val tableHeader = ByteBuffer.allocate(tableHeaderSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0002.toShort()) // RES_TABLE_TYPE
            putShort(tableHeaderSize.toShort())
            putInt(totalTableSize)
            putInt(1) // packageCount
        }.array()

        return ByteArrayOutputStream(totalTableSize).apply {
            write(tableHeader)
            write(globalPoolBytes)
            write(pkgHeader)
            write(pkgBody)
        }.toByteArray()
    }

    private fun buildTypeSpecChunk(typeId: Int, count: Int): ByteArray {
        val headerSize = 16
        val chunkSize = headerSize + count * 4
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0202.toShort()) // RES_TABLE_TYPE_SPEC_TYPE
            putShort(headerSize.toShort())
            putInt(chunkSize)
            put(typeId.toByte())
            put(0)
            putShort(0)
            putInt(count)
            repeat(count) { putInt(0) }
        }.array()
    }

    private fun buildTypeChunk(
        typeId: Int,
        keyStartIndex: Int,
        values: List<Pair<Int, Int>>
    ): ByteArray {
        val count = values.size
        // ResTable_type header (84 bytes incl. ResTable_config of 64 bytes)
        val headerSize = 84
        val offsetsSize = count * 4
        val entriesStart = headerSize + offsetsSize
        val entrySizeBytes = 16 // 8-byte ResTable_entry + 8-byte Res_value
        val chunkSize = entriesStart + count * entrySizeBytes

        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0201.toShort()) // RES_TABLE_TYPE_TYPE
            putShort(headerSize.toShort())
            putInt(chunkSize)
            put(typeId.toByte())
            put(0)
            putShort(0)
            putInt(count)
            putInt(entriesStart)
            // ResTable_config (64 bytes, first 4 bytes = size 64)
            putInt(64)
            put(ByteArray(60))

            // Entry offsets
            for (i in 0 until count) {
                putInt(i * entrySizeBytes)
            }

            // Entries
            for (i in 0 until count) {
                val (vType, vData) = values[i]
                // ResTable_entry (8 bytes)
                putShort(8) // size
                putShort(0) // flags (simple)
                putInt(keyStartIndex + i) // key string index
                // Res_value (8 bytes)
                putShort(8) // size
                put(0) // res0
                put(vType.toByte())
                putInt(vData)
            }
        }.array()
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_BOOLEAN = 0x12

    private data class AxmlAttr(
        val namespace: String?,
        val name: String,
        val resId: Int,
        val type: Int,
        val value: Any
    )

    private data class AxmlNode(
        val tag: String,
        val attrs: List<AxmlAttr>,
        val children: List<AxmlNode> = emptyList(),
        val text: String? = null
    )

    private class AxmlBuilder {
        private val attrNameToId = LinkedHashMap<String, Int>()
        private val allStrings = ArrayList<String>()
        private val stringIdxMap = HashMap<String, Int>()

        fun registerAttr(name: String, resId: Int) {
            attrNameToId[name] = resId
        }

        private fun intern(str: String): Int {
            return stringIdxMap.getOrPut(str) {
                allStrings.add(str)
                allStrings.size - 1
            }
        }

        fun encode(root: AxmlNode, useAndroidNs: Boolean): ByteArray {
            // 1. Pre-intern attribute names that have resource IDs so string pool order matches resourceId array
            val resourceIds = ArrayList<Int>()
            for ((attrName, resId) in attrNameToId) {
                intern(attrName)
                resourceIds.add(resId)
            }
            if (useAndroidNs) {
                intern("android")
                intern(ANDROID_NS)
            }

            // Collect all strings recursively
            fun collect(node: AxmlNode) {
                intern(node.tag)
                for (a in node.attrs) {
                    if (a.namespace != null) intern(a.namespace)
                    intern(a.name)
                    if (a.type == TYPE_STRING) intern(a.value.toString())
                }
                if (node.text != null) intern(node.text)
                node.children.forEach { collect(it) }
            }
            collect(root)

            val stringPoolBytes = encodeStringPool(allStrings, utf8 = false)
            val resMapChunk = if (resourceIds.isNotEmpty()) {
                val sz = 8 + resourceIds.size * 4
                ByteBuffer.allocate(sz).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(0x0180.toShort()) // RES_XML_RESOURCE_MAP_TYPE
                    putShort(8)
                    putInt(sz)
                    resourceIds.forEach { putInt(it) }
                }.array()
            } else ByteArray(0)

            val body = ByteArrayOutputStream()
            if (useAndroidNs) {
                body.write(encodeNamespaceChunk(0x0100, intern("android"), intern(ANDROID_NS)))
            }
            writeNode(body, root)
            if (useAndroidNs) {
                body.write(encodeNamespaceChunk(0x0101, intern("android"), intern(ANDROID_NS)))
            }

            val bodyBytes = body.toByteArray()
            val totalSize = 8 + stringPoolBytes.size + resMapChunk.size + bodyBytes.size
            val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0003.toShort()) // RES_XML_TYPE
                putShort(8)
                putInt(totalSize)
            }.array()

            return ByteArrayOutputStream(totalSize).apply {
                write(header)
                write(stringPoolBytes)
                write(resMapChunk)
                write(bodyBytes)
            }.toByteArray()
        }

        private fun encodeNamespaceChunk(chunkType: Int, prefixIdx: Int, uriIdx: Int): ByteArray {
            return ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(chunkType.toShort())
                putShort(16)
                putInt(24)
                putInt(1)
                putInt(-1)
                putInt(prefixIdx)
                putInt(uriIdx)
            }.array()
        }

        private fun writeNode(out: ByteArrayOutputStream, node: AxmlNode) {
            val attrCount = node.attrs.size
            val startSize = 36 + attrCount * 20
            val startBuf = ByteBuffer.allocate(startSize).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0102.toShort()) // RES_XML_START_ELEMENT_TYPE
                putShort(16)
                putInt(startSize)
                putInt(1) // lineNumber
                putInt(-1) // comment
                putInt(-1) // ns
                putInt(intern(node.tag))
                putShort(20) // attributeStart
                putShort(20) // attributeSize
                putShort(attrCount.toShort())
                putShort(0) // idIndex
                putShort(0) // classIndex
                putShort(0) // styleIndex

                for (a in node.attrs) {
                    val nsIdx = if (a.namespace != null) intern(a.namespace) else -1
                    val nameIdx = intern(a.name)
                    val rawStrIdx = if (a.type == TYPE_STRING) intern(a.value.toString()) else -1
                    val dataVal = when (a.type) {
                        TYPE_STRING -> rawStrIdx
                        else -> (a.value as Number).toInt()
                    }
                    putInt(nsIdx)
                    putInt(nameIdx)
                    putInt(rawStrIdx)
                    putShort(8) // Res_value size
                    put(0) // res0
                    put(a.type.toByte())
                    putInt(dataVal)
                }
            }.array()
            out.write(startBuf)

            if (node.text != null) {
                val textBuf = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(0x0104.toShort()) // RES_XML_CDATA_TYPE
                    putShort(16)
                    putInt(28)
                    putInt(1)
                    putInt(-1)
                    putInt(intern(node.text))
                    putShort(8)
                    put(0)
                    put(0)
                    putInt(0)
                }.array()
                out.write(textBuf)
            }

            for (child in node.children) {
                writeNode(out, child)
            }

            val endBuf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0103.toShort()) // RES_XML_END_ELEMENT_TYPE
                putShort(16)
                putInt(24)
                putInt(1)
                putInt(-1)
                putInt(-1)
                putInt(intern(node.tag))
            }.array()
            out.write(endBuf)
        }
    }

    private fun encodeStringPool(strings: List<String>, utf8: Boolean): ByteArray {
        val dataOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = dataOut.size()
            val s = strings[i]
            if (utf8) {
                val bytes = s.toByteArray(Charsets.UTF_8)
                writeUtf8Length(dataOut, s.length)
                writeUtf8Length(dataOut, bytes.size)
                dataOut.write(bytes)
                dataOut.write(0)
            } else {
                val chars = s.toCharArray()
                writeUtf16Length(dataOut, chars.size)
                val b = ByteBuffer.allocate(chars.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (c in chars) b.putShort(c.code.toShort())
                dataOut.write(b.array())
                dataOut.write(0)
                dataOut.write(0)
            }
        }
        while (dataOut.size() % 4 != 0) dataOut.write(0)

        val dataBytes = dataOut.toByteArray()
        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val chunkSize = stringsStart + dataBytes.size

        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001.toShort()) // RES_STRING_POOL_TYPE
            putShort(headerSize.toShort())
            putInt(chunkSize)
            putInt(strings.size)
            putInt(0) // styleCount
            putInt(if (utf8) 0x100 else 0)
            putInt(stringsStart)
            putInt(0) // stylesStart
            offsets.forEach { putInt(it) }
            put(dataBytes)
        }.array()
    }

    private fun writeUtf8Length(out: ByteArrayOutputStream, len: Int) {
        if (len < 0x80) {
            out.write(len)
        } else {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        }
    }

    private fun writeUtf16Length(out: ByteArrayOutputStream, len: Int) {
        if (len < 0x8000) {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        } else {
            val high = ((len shr 16) and 0x7FFF) or 0x8000
            out.write(high and 0xFF)
            out.write((high shr 8) and 0xFF)
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
    }
}
