package com.thiru.wealthlens.tax.planning.documents.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.thiru.wealthlens.testsupport.TestPdfs;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Where a word is printed comes from the widths of its own characters (W-670). */
@Tag("unit")
class PrintedTextTest {

    @Test
    void words_whenCharactersDifferInWidth_placesEachWordByItsOwnCharacters() {
        // Given Helvetica's published widths, in thousandths of the size: i 222, space 278, W 944
        byte[] pdf = TestPdfs.line("iiii WW", 100);

        // When
        PdfText read = PdfReadChild.read(pdf, PdfText.Depth.WORDS);

        // Then at 10 points "iiii" is 8.88 wide, "WW" starts 2.78 after it and is 18.88 wide
        assertThat(read.words()).extracting(PrintedText.Word::text).containsExactly("iiii", "WW");
        PrintedText.Word narrow = read.words().getFirst();
        PrintedText.Word wide = read.words().getLast();
        assertThat(narrow.left()).isCloseTo(100.0f, within(0.02f));
        assertThat(narrow.right()).isCloseTo(108.88f, within(0.02f));
        assertThat(wide.left()).isCloseTo(111.66f, within(0.02f));
        assertThat(wide.right()).isCloseTo(130.54f, within(0.02f));
    }
}
