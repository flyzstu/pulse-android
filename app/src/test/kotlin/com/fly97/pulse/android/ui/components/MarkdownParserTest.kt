package com.fly97.pulse.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun `parses headings paragraphs lists quotes rules code blocks and tables`() {
        val md = """
            # Release Notes

            Deploy **succeeded** with `v0.7.0`.

            > All checks passed.

            - Item one
            - Item two

            1. First step
            2. Second step

            ---

            ```bash
            kubectl apply -f fly97.yaml
            ```

            | Service | Latency | Speed |
            | --- | --- | --- |
            | kcp | 131 ms | 17.63 MB/s |
            | tls | 180 ms | 18.59 MB/s |
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(8, blocks.size)
        assertEquals(MdBlock.Heading(1, "Release Notes"), blocks[0])
        assertEquals(MdBlock.Paragraph("Deploy **succeeded** with `v0.7.0`."), blocks[1])
        assertEquals(MdBlock.Blockquote("All checks passed."), blocks[2])
        assertEquals(MdBlock.BulletList(listOf("Item one", "Item two")), blocks[3])
        assertEquals(MdBlock.OrderedList(listOf("1." to "First step", "2." to "Second step")), blocks[4])
        assertEquals(MdBlock.Rule, blocks[5])
        assertEquals(MdBlock.CodeBlock("bash", "kubectl apply -f fly97.yaml"), blocks[6])
        assertTrue(blocks[7] is MdBlock.Table)
        val table = blocks[7] as MdBlock.Table
        assertEquals(listOf("Service", "Latency", "Speed"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("kcp", "131 ms", "17.63 MB/s"), table.rows[0])
    }
}
