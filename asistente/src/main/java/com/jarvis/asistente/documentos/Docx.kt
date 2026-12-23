package com.jarvis.asistente.documentos

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Un párrafo del documento. [nivel]: 0 = texto normal, 1 = título, 2 = subtítulo. */
data class Parrafo(val texto: String, val nivel: Int = 0)

/**
 * Escribe un archivo de Word (.docx) sin librerías: un .docx es un ZIP con unos pocos XML.
 * Lleva los estilos «Título» y «Subtítulo» de verdad, para que Word los reconozca.
 */
object Docx {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val CAB = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

    fun crear(parrafos: List<Parrafo>): ByteArray {
        val salida = ByteArrayOutputStream()
        ZipOutputStream(salida).use { z ->
            fun parte(nombre: String, xml: String) {
                z.putNextEntry(ZipEntry(nombre)); z.write((CAB + xml).toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            parte("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>""")
            parte("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            parte("word/_rels/document.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            parte("word/styles.xml", estilos())
            parte("word/document.xml", documento(parrafos))
        }
        return salida.toByteArray()
    }

    private fun documento(l: List<Parrafo>) = buildString {
        append("<w:document xmlns:w=\"$W\"><w:body>")
        for (p in l) {
            append("<w:p>")
            if (p.nivel > 0) append("<w:pPr><w:pStyle w:val=\"Heading${p.nivel}\"/></w:pPr>")
            append("<w:r><w:t xml:space=\"preserve\">").append(escapar(p.texto)).append("</w:t></w:r></w:p>")
        }
        if (l.isEmpty()) append("<w:p/>")
        // Hoja A4 con márgenes de 2,5 cm.
        append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1417\" w:right=\"1417\" w:bottom=\"1417\" w:left=\"1417\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>")
        append("</w:body></w:document>")
    }

    private fun estilos(): String {
        fun titulo(n: Int, nombre: String, tam: Int) = "<w:style w:type=\"paragraph\" w:styleId=\"Heading$n\"><w:name w:val=\"$nombre\"/>" +
            "<w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/>" +
            "<w:outlineLvl w:val=\"${n - 1}\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"$tam\"/></w:rPr></w:style>"
        return "<w:styles xmlns:w=\"$W\"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/>" +
            "<w:sz w:val=\"22\"/><w:lang w:val=\"es-AR\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"160\" w:line=\"259\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
            "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
            titulo(1, "heading 1", 32) + titulo(2, "heading 2", 26) + "</w:styles>"
    }

    /** Escapa XML y descarta los caracteres de control que Word rechaza. */
    fun escapar(t: String) = t.filter { it >= ' ' || it == '\t' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
