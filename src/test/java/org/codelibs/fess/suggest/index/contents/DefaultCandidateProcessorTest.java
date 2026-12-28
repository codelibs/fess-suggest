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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.Set;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

/** The tests of {@link DefaultCandidateProcessor}, and of {@link EnglishCandidateProcessor}, which has no rule of its own. */
public class DefaultCandidateProcessorTest {

    /** The optional rules are on, so that a length rule applied by mistake is detected. */
    private final CandidateOptions options = new CandidateOptions(true, true, true, true, true, 5, 20, Set.of(), Set.of());

    private final KuromojiTokenizerRules tokenizerRules = new KuromojiTokenizerRules(options);

    private final SuggestionCandidateProcessor defaultProcessor = new DefaultCandidateProcessor(options, tokenizerRules);

    private final SuggestionCandidateProcessor englishProcessor = new EnglishCandidateProcessor(options, tokenizerRules);

    @Test
    public void test_findDocumentWordExclusion_onlyLanguageIndependentRules() {
        for (final SuggestionCandidateProcessor processor : processors()) {
            assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findDocumentWordExclusion("っ"));
            assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findDocumentWordExclusion(""));
            assertEquals(FragmentExclusion.SYMBOL_ONLY, processor.findDocumentWordExclusion("!?"));
            for (final String word : new String[] { "a", "jp", "あ", "月", "ゃんぴおんず" }) {
                assertNull(word, processor.findDocumentWordExclusion(word));
            }
        }
    }

    @Test
    public void test_findSearchWordExclusion_onlyLanguageIndependentRules() {
        for (final SuggestionCandidateProcessor processor : processors()) {
            assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findSearchWordExclusion("ッ"));
            assertEquals(FragmentExclusion.SYMBOL_ONLY, processor.findSearchWordExclusion("!?"));
            for (final String word : new String[] { "a", "月", "ゃんぴおんず" }) {
                assertNull(word, processor.findSearchWordExclusion(word));
            }
        }
    }

    @Test
    public void test_findCompoundWordExclusion_excludesNothing() {
        for (final SuggestionCandidateProcessor processor : processors()) {
            assertNull(processor.findCompoundWordExclusion("ゃん大会"));
            assertNull(processor.findCompoundWordExclusion("ai"));
        }
    }

    @Test
    public void test_fragmentFilterDisabled_excludesNothing() {
        final CandidateOptions disabled = new CandidateOptions(false, false, false, true, true, 5, 20, Set.of(), Set.of());
        final SuggestionCandidateProcessor processor = new DefaultCandidateProcessor(disabled, tokenizerRules);

        for (final String word : new String[] { "っ", "!?", "" }) {
            assertNull(word, processor.findDocumentWordExclusion(word));
            assertNull(word, processor.findSearchWordExclusion(word));
        }
    }

    @Test
    public void test_tokenizerJudgments_areThoseOfKuromoji() {
        final AnalyzeToken inflected =
                new AnalyzeToken("大き", 0, 0, 2, 1, "word", Map.of("partOfSpeech", "形容詞-自立", "inflectionForm", "ガル接続"));

        for (final SuggestionCandidateProcessor processor : processors()) {
            assertTrue(processor.isInflectedForm(inflected));
            assertSame(tokenizerRules.compoundWordExtractors(), processor.compoundWordExtractors());
        }
    }

    private SuggestionCandidateProcessor[] processors() {
        return new SuggestionCandidateProcessor[] { defaultProcessor, englishProcessor };
    }
}
