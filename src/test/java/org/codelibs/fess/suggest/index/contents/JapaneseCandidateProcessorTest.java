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

import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.NOUN;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.NUMBER;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.surfacesOf;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.t;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.textOf;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.tokens;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

public class JapaneseCandidateProcessorTest {

    private final SuggestionCandidateProcessor processor =
            new JapaneseCandidateProcessor(new JapaneseCandidateOptions(true, true, true, true, true, 5, 20, Set.of(), Set.of()));

    @Test
    public void test_compoundWordExtractors_nounsThenNumbers() {
        assertEquals(List.of(JapaneseNounCompoundExtractor.class, JapaneseNumericCompoundExtractor.class),
                processor.compoundWordExtractors().stream().map(Object::getClass).collect(Collectors.toList()));
    }

    @Test
    public void test_compoundWordExtractors_trimEndsWithoutLanguage() {
        // The extraction takes no language, so it works for a document that does not specify "ja".
        final List<AnalyzeToken> tokens = tokens(t("ー", NOUN), t("東京", NOUN), t("タワー", NOUN), t("2", NUMBER));
        final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);

        final List<String> surfaces = processor.compoundWordExtractors()
                .stream()
                .flatMap(extractor -> surfacesOf(extractor.extract(tokens, textOf(tokens), degradations)).stream())
                .collect(Collectors.toList());

        assertEquals(List.of("東京タワー", "東京タワー2"), surfaces);
    }

    @Test
    public void test_fragmentFilterDisabled_excludesNothingAndKeepsSokuonChouonAtEnds() {
        final SuggestionCandidateProcessor unfiltered =
                new JapaneseCandidateProcessor(new JapaneseCandidateOptions(false, false, false, true, true, 5, 20, Set.of(), Set.of()));

        assertNull(unfiltered.findDocumentWordExclusion("っ", "ja"));
        assertNull(unfiltered.findCompoundWordExclusion("ゃん大会", "ja"));
        assertNull(unfiltered.findSearchWordExclusion("っ"));

        final List<AnalyzeToken> tokens = tokens(t("ー", NOUN), t("東京", NOUN), t("っ", NOUN));
        final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);
        assertEquals(List.of("ー東京っ"), surfacesOf(unfiltered.compoundWordExtractors().get(0).extract(tokens, textOf(tokens), degradations)));
    }

    @Test
    public void test_findSearchWordExclusion_onlyLanguageIndependentRules() {
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, processor.findSearchWordExclusion("っ"));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, processor.findSearchWordExclusion("・"));
        assertNull(processor.findSearchWordExclusion("ai"));
    }

    @Test
    public void test_isInflectedForm() {
        assertTrue(processor.isInflectedForm(adjective("大き", "連用タ接続")));
        assertFalse(processor.isInflectedForm(adjective("大きい", "基本形")));
    }

    private static AnalyzeToken adjective(final String term, final String inflectionForm) {
        return new AnalyzeToken(term, 0, 0, term.length(), 1, "word", Map.of("partOfSpeech", "形容詞-自立", "inflectionForm", inflectionForm));
    }

    @Test
    public void test_findCompoundWordExclusion_onlyHeadRule() {
        assertEquals(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD, processor.findCompoundWordExclusion("ゃん大会", "ja"));
        assertNull(processor.findCompoundWordExclusion("ゃん大会", "en"));
        // Excluded as a fragment by fess.suggest.fragment.latin.short.enabled, but not as a compound word.
        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, processor.findDocumentWordExclusion("ai", "ja"));
        assertNull(processor.findCompoundWordExclusion("ai", "ja"));
    }
}
