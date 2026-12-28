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
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWordExtractor;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

public class KuromojiTokenizerRulesTest {

    private final KuromojiTokenizerRules rules =
            new KuromojiTokenizerRules(new CandidateOptions(true, false, false, true, true, 5, 20, Set.of(), Set.of()));

    @Test
    public void test_compoundWordExtractors_nounsThenNumbers() {
        assertEquals(List.of(JapaneseNounCompoundExtractor.class, JapaneseNumericCompoundExtractor.class),
                rules.compoundWordExtractors().stream().map(Object::getClass).collect(Collectors.toList()));
    }

    @Test
    public void test_compoundWordExtractors_trimEnds() {
        final List<AnalyzeToken> tokens = tokens(t("ー", NOUN), t("東京", NOUN), t("タワー", NOUN), t("2", NUMBER));

        assertEquals(List.of("東京タワー", "東京タワー2"), extractAll(rules, tokens, EnumSet.noneOf(CompoundDegradation.class)));
    }

    @Test
    public void test_fragmentFilterDisabled_keepsSokuonChouonAtEnds() {
        final KuromojiTokenizerRules unfiltered =
                new KuromojiTokenizerRules(new CandidateOptions(false, false, false, true, true, 5, 20, Set.of(), Set.of()));
        final List<AnalyzeToken> tokens = tokens(t("ー", NOUN), t("東京", NOUN), t("っ", NOUN));

        assertEquals(List.of("ー東京っ"), extractAll(unfiltered, tokens, EnumSet.noneOf(CompoundDegradation.class)));
    }

    @Test
    public void test_isInflectedForm() {
        assertTrue(rules.isInflectedForm(adjective("大き", "連用タ接続")));
        assertFalse(rules.isInflectedForm(adjective("大きい", "基本形")));
    }

    @Test
    public void test_tokensWithoutPartOfSpeech_areNotJudged() {
        final List<Map<String, Object>> attributesWithoutPartOfSpeech = new ArrayList<>();
        attributesWithoutPartOfSpeech.add(null);
        attributesWithoutPartOfSpeech.add(Map.of());
        attributesWithoutPartOfSpeech.add(Map.of("reading", "トウキョウ", "inflectionForm", "連用タ接続"));

        for (final Map<String, Object> attributes : attributesWithoutPartOfSpeech) {
            final List<AnalyzeToken> tokens = List.of(new AnalyzeToken("東京", 0, 0, 2, 1, "word", attributes),
                    new AnalyzeToken("2026", 1, 2, 6, 1, "word", attributes), new AnalyzeToken("年", 2, 6, 7, 1, "word", attributes));
            final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);

            assertEquals(String.valueOf(attributes), List.of(), extractAll(rules, tokens, degradations));
            assertEquals(String.valueOf(attributes), Set.of(), degradations);
            for (final AnalyzeToken token : tokens) {
                assertFalse(String.valueOf(attributes), rules.isInflectedForm(token));
            }
        }
    }

    private static List<String> extractAll(final KuromojiTokenizerRules tokenizerRules, final List<AnalyzeToken> tokens,
            final Set<CompoundDegradation> degradations) {
        final List<String> surfaces = new ArrayList<>();
        for (final CompoundWordExtractor extractor : tokenizerRules.compoundWordExtractors()) {
            surfaces.addAll(surfacesOf(extractor.extract(tokens, textOf(tokens), degradations)));
        }
        return surfaces;
    }

    private static AnalyzeToken adjective(final String term, final String inflectionForm) {
        return new AnalyzeToken(term, 0, 0, term.length(), 1, "word", Map.of("partOfSpeech", "形容詞-自立", "inflectionForm", inflectionForm));
    }
}
