package com.worklog.app

import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 纯 Kotlin 生成 OOXML（xlsx），无第三方依赖。
 * 逻辑与 iOS 版 XLSXWriter.swift 完全一致。
 * 行数据由网页侧计算后以 JSON 传入：
 * [{"text":"...","sales":"...","kind":"售前","red":true,"isNewDay":true,"serial":46234}]
 */
object XlsxWriter {

    private data class Row(
        val text: String, val sales: String, val kind: String,
        val red: Boolean, val isNewDay: Boolean, val serial: Int?,
        val weekend: Boolean = false
    )

    fun build(rowsJson: String): ByteArray {
        val rows = mutableListOf<Row>()
        try {
            val arr = JSONArray(rowsJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val serial = if (o.isNull("serial")) null else o.optInt("serial")
                rows.add(Row(
                    o.optString("text", ""),
                    o.optString("sales", ""),
                    o.optString("kind", ""),
                    o.optBoolean("red", false),
                    o.optBoolean("isNewDay", false),
                    serial,
                    o.optBoolean("weekend", false)
                ))
            }
        } catch (e: Exception) {
            // 空数据也生成一个合法的 xlsx
        }

        val files = linkedMapOf(
            "[Content_Types].xml" to contentTypes,
            "_rels/.rels" to rootRels,
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to workbookRels,
            "xl/styles.xml" to styles,
            "xl/worksheets/sheet1.xml" to worksheet(rows)
        )

        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            for ((path, content) in files) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private val header = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"

    private val contentTypes = header + """
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>
""".trimIndent()

    private val rootRels = header + """
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>
""".trimIndent()

    private val workbook = header + """
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
</workbook>
""".trimIndent()

    private val workbookRels = header + """
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>
""".trimIndent()

    private val styles = header + """
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="yyyy/m/d;@"/></numFmts>
<fonts count="2">
<font><sz val="11"/><color theme="1"/><name val="Calibri"/><family val="2"/></font>
<font><sz val="11"/><color rgb="FFFF0000"/><name val="Calibri"/><family val="2"/></font>
</fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFFFFF00"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="8">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="164" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1" applyNumberFormat="1"/>
<xf numFmtId="0" fontId="0" fillId="2" borderId="0" xfId="0" applyFill="1"/>
<xf numFmtId="164" fontId="0" fillId="2" borderId="0" xfId="0" applyFill="1" applyNumberFormat="1"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
<xf numFmtId="164" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyNumberFormat="1"/>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>
""".trimIndent()

    private fun escape(s: String): String {
        val out = StringBuilder()
        for (ch in s) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&apos;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun cell(ref: String, value: String, style: Int): String {
        if (value.isEmpty()) return "<c r=\"$ref\" s=\"$style\"/>"
        return "<c r=\"$ref\" s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escape(value)}</t></is></c>"
    }

    private fun worksheet(rows: List<Row>): String {
        val starts = mutableListOf<Int>()
        rows.forEachIndexed { i, r -> if (r.isNewDay) starts.add(i) }
        starts.add(rows.size)
        val merges = mutableListOf<String>()
        if (rows.isNotEmpty()) {
            for (k in 0 until starts.size - 1) {
                val s = starts[k] + 1
                val e = starts[k + 1]
                if (e > s) merges.add("A$s:A$e")
            }
        }

        val body = StringBuilder()
        rows.forEachIndexed { i, r ->
            val n = i + 1
            val line = StringBuilder("<row r=\"$n\">")
            if (r.serial != null && r.isNewDay) {
                line.append("<c r=\"A$n\" s=\"1\"><v>${r.serial}</v></c>")
            } else {
                line.append("<c r=\"A$n\" s=\"1\"/>")
            }
            val txtStyle = if (r.weekend) (if (r.red) 6 else 4) else (if (r.red) 2 else 0)
            line.append(cell("B$n", r.text, txtStyle))
            line.append(cell("C$n", r.sales, txtStyle))
            line.append(cell("D$n", r.kind, txtStyle))
            line.append("</row>")
            body.append(line)
        }

        val dimension = if (rows.isEmpty()) "A1:D1" else "A1:D${rows.size}"
        var mergeXml = ""
        if (merges.isNotEmpty()) {
            mergeXml = "<mergeCells count=\"${merges.size}\">"
            for (m in merges) mergeXml += "<mergeCell ref=\"$m\"/>"
            mergeXml += "</mergeCells>"
        }

        return header + """
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<dimension ref="$dimension"/>
<sheetViews><sheetView workbookViewId="0"/></sheetViews>
<sheetFormatPr defaultRowHeight="15.75"/>
<cols>
<col min="1" max="1" width="14" customWidth="1"/>
<col min="2" max="2" width="50" customWidth="1"/>
<col min="3" max="3" width="13" customWidth="1"/>
<col min="4" max="4" width="8" customWidth="1"/>
</cols>
<sheetData>$body</sheetData>
$mergeXml
</worksheet>
""".trimIndent()
    }
}
