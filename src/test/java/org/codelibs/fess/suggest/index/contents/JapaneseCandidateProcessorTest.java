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
import static org.junit.Assert.assertNull;

import java.util.Set;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.junit.Test;

public class JapaneseCandidateProcessorTest {

    private final SuggestionCandidateProcessor processor =
            processorOf(new CandidateOptions(true, true, true, true, true, 5, 20, Set.of(), Set.of()));

    private static SuggestionCandidateProcessor processorOf(final CandidateOptions options) {
        return new JapaneseCandidateProcessor(options, new KuromojiTokenizerRules(options));
    }

    @Test
    public void test_findDocumentWordExclusion_languageIndependentRulesTakePrecedence() {
        // Also a single kana and a head with a long vowel mark.
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findDocumentWordExclusion("っ"));
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findDocumentWordExclusion("ーー"));
        // The rules of Japanese are not given an empty word.
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findDocumentWordExclusion(""));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, processor.findDocumentWordExclusion("・"));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, processor.findDocumentWordExclusion("😀"));
    }

    @Test
    public void test_findDocumentWordExclusion_lengthAndHeadRules() {
        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, processor.findDocumentWordExclusion("a"));
        assertEquals(FragmentExclusion.SINGLE_KANA, processor.findDocumentWordExclusion("あ"));
        assertEquals(FragmentExclusion.SINGLE_HAN, processor.findDocumentWordExclusion("月"));
        assertEquals(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD, processor.findDocumentWordExclusion("ゃんぴおんず"));
        assertNull(processor.findDocumentWordExclusion("東京"));
    }

    @Test
    public void test_fragmentFilterDisabled_excludesNothing() {
        final SuggestionCandidateProcessor unfiltered =
                processorOf(new CandidateOptions(false, true, true, true, true, 5, 20, Set.of(), Set.of()));

        for (final String word : new String[] { "っ", "・", "a", "あ", "月", "jp", "ゃんぴおんず" }) {
            assertNull(word, unfiltered.findDocumentWordExclusion(word));
        }
        assertNull(unfiltered.findCompoundWordExclusion("ゃん大会"));
        assertNull(unfiltered.findSearchWordExclusion("っ"));
    }

    @Test
    public void test_findSearchWordExclusion_onlyLanguageIndependentRules() {
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findSearchWordExclusion("っ"));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, processor.findSearchWordExclusion("・"));
        assertNull(processor.findSearchWordExclusion("ai"));
        assertNull(processor.findSearchWordExclusion("あ"));
        assertNull(processor.findSearchWordExclusion("ゃんぴおんず"));
    }

    @Test
    public void test_findCompoundWordExclusion_onlyHeadRule() {
        assertEquals(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD, processor.findCompoundWordExclusion("ゃん大会"));
        // Excluded as a fragment by fess.suggest.fragment.latin.short.enabled, but not as a compound word.
        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, processor.findDocumentWordExclusion("ai"));
        assertNull(processor.findCompoundWordExclusion("ai"));
    }
}
