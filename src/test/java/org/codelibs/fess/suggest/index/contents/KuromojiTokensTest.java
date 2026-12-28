/*
 * Copyright 2012-2025 CodeLibs Project and the Others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied. See the License for the specific language
 * governing permissions and limitations under the License.
 */
package org.codelibs.fess.suggest.index.contents;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

public class KuromojiTokensTest {

    private static AnalyzeToken token(final String term, final Map<String, Object> attributes) {
        return new AnalyzeToken(term, 0, 0, term.length(), 1, "word", attributes);
    }

    private static AnalyzeToken adjective(final String inflectionForm) {
        return token("大き", Map.of("partOfSpeech", "形容詞-自立", "inflectionForm", inflectionForm));
    }

    private static AnalyzeToken partOfSpeech(final String term, final String partOfSpeech) {
        return token(term, Map.of("partOfSpeech", partOfSpeech));
    }

    @Test
    public void test_isInflectedAdjective() {
        assertTrue(KuromojiTokens.isInflectedAdjective(adjective("ガル接続")));
        assertFalse(KuromojiTokens.isInflectedAdjective(adjective("基本形")));
        assertFalse(KuromojiTokens.isInflectedAdjective(adjective("")));
        assertFalse(KuromojiTokens.isInflectedAdjective(token("なかっ", Map.of("partOfSpeech", "助動詞", "inflectionForm", "連用タ接続"))));
        assertFalse(KuromojiTokens.isInflectedAdjective(partOfSpeech("大き", "形容詞-自立")));
        assertFalse(KuromojiTokens.isInflectedAdjective(token("大き", Map.of("partOfSpeech", "形容詞-自立", "inflectionForm", 1))));
        assertFalse(KuromojiTokens.isInflectedAdjective(token("大き", null)));
    }

    @Test
    public void test_partOfSpeechOf_missingOrNotString_isEmpty() {
        assertEquals("", KuromojiTokens.partOfSpeechOf(token("東京", null)));
        assertEquals("", KuromojiTokens.partOfSpeechOf(token("東京", Map.of())));
        assertEquals("", KuromojiTokens.partOfSpeechOf(token("東京", Map.of("partOfSpeech", 1))));
    }

    @Test
    public void test_isCompoundTarget() {
        assertTrue(KuromojiTokens.isCompoundTarget(partOfSpeech("東京", "名詞-固有名詞-地域-一般")));
        assertTrue(KuromojiTokens.isCompoundTarget(partOfSpeech("健康", "名詞-形容動詞語幹")));
        assertFalse(KuromojiTokens.isCompoundTarget(partOfSpeech("1", "名詞-数")));
        assertFalse(KuromojiTokens.isCompoundTarget(partOfSpeech("個", "名詞-接尾-助数詞")));
        assertFalse(KuromojiTokens.isCompoundTarget(token("東京", null)));
    }

    @Test
    public void test_numbers() {
        assertTrue(KuromojiTokens.isNumber(partOfSpeech("三", "名詞-数")));
        assertFalse(KuromojiTokens.isAsciiNumber(partOfSpeech("三", "名詞-数")));
        assertTrue(KuromojiTokens.isAsciiNumber(partOfSpeech("2026", "名詞-数")));
        assertFalse(KuromojiTokens.isAsciiNumber(partOfSpeech("2026", "名詞-一般")));
    }

    @Test
    public void test_readingOrLowerCaseSurfaceOf() {
        assertEquals("トウキョウ", KuromojiTokens.readingOrLowerCaseSurfaceOf(token("東京", Map.of("reading", "トウキョウ"))));
        assertEquals("abc", KuromojiTokens.readingOrLowerCaseSurfaceOf(token("ABC", Map.of("reading", ""))));
        assertEquals("abc", KuromojiTokens.readingOrLowerCaseSurfaceOf(token("ABC", Map.of("reading", 1))));
        assertEquals("abc", KuromojiTokens.readingOrLowerCaseSurfaceOf(token("ABC", null)));
    }
}
