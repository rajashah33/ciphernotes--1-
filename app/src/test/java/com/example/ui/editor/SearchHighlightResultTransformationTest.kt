package com.example.ui.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHighlightResultTransformationTest {

    @Test
    fun `line numbers are visual and map cursor offsets to original text`() {
        val result = SearchHighlightResultTransformation(
            query = "",
            showLineNumbers = true,
            lineNumberColor = Color.Blue,
            lineNumberBackground = Color.DarkGray,
            lineNumberFontSizeSp = 16f,
            highlightColor = Color.Yellow,
            textColor = Color.Black
        ).filter(AnnotatedString("alpha\nbeta"))

        assertEquals(" 1 alpha\n 2 beta", result.text.text)
        assertEquals(12, result.offsetMapping.originalToTransformed(6))
        assertEquals(6, result.offsetMapping.transformedToOriginal(10))
    }
}
