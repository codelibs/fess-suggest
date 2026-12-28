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

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.SuggestTestServer;
import org.codelibs.fess.suggest.Suggester;
import org.codelibs.fess.suggest.analysis.SuggestAnalyzer;
import org.codelibs.fess.suggest.constants.FieldNames;
import org.codelibs.fess.suggest.converter.ReadingConverter;
import org.codelibs.fess.suggest.entity.SuggestItem;
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.codelibs.fess.suggest.normalizer.NormalizerChain;
import org.codelibs.fess.suggest.settings.AnalyzerSettings;
import org.codelibs.fess.suggest.settings.SuggestSettings;
import org.codelibs.fess.suggest.util.SuggestUtil;
import org.codelibs.fesen.opensearch.action.support.WriteRequest;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Runs the combinations of the language of a document and the analyzer selected for it with the real analyzers on the embedded node.
 */
public class CandidateSelectionIntegrationTest {

    /** A field without a mapping: the analyzer is selected by the language. */
    private static final String FIELD = "content";

    /** A field mapped to the analyzer of the standard tokenizer, also for the documents of "ja". */
    private static final String STANDARD_FIELD = "standard_content";

    /** A field mapped to the analyzer of Kuromoji, also for the documents of "en". */
    private static final String KUROMOJI_FIELD = "kuromoji_content";

    /** 新型コロナ is a compound word, なかっ is an inflected adjective, and x is a single letter, for Kuromoji. */
    private static final String TEXT = "新型コロナ なかっ x";

    private static SuggestTestServer server;

    private static SuggestAnalyzer analyzer;

    @BeforeClass
    public static void beforeClass() throws Exception {
        server = SuggestTestServer.start("CandidateSelectionIntegrationTest");
        server.runner().ensureYellow();
        final SuggestSettings settings = Suggester.builder().build(server.client(), "candidateSelectionTest").settings();
        addContentsAnalyzerMapping(settings, STANDARD_FIELD, "contents_analyzer_en");
        addContentsAnalyzerMapping(settings, KUROMOJI_FIELD, "contents_analyzer_ja");
        settings.analyzer().init();
        analyzer = SuggestUtil.createDefaultAnalyzer(server.client(), settings);
    }

    @AfterClass
    public static void afterClass() throws Exception {
        server.close();
    }

    @Test
    public void test_japaneseAndUnspecified_useKuromojiAndTheRulesOfJapanese() throws Exception {
        for (final String lang : new String[] { "ja", null, "" }) {
            final DefaultContentsParser parser = new DefaultContentsParser();

            final List<String> texts = parse(parser, FIELD, lang);

            assertTrue(lang + ": " + texts, texts.contains("新型コロナ"));
            assertFalse(lang + ": " + texts, texts.contains("なかっ"));
            assertFalse(lang + ": " + texts, texts.contains("x"));
            assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.INFLECTION_FORM));
            assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.ALPHANUMERIC_SHORT));
        }
    }

    @Test
    public void test_supportedLanguages_useTheStandardTokenizerWithoutTheRulesOfJapanese() throws Exception {
        for (final String lang : new String[] { "en", "ko" }) {
            final DefaultContentsParser parser = new DefaultContentsParser();

            final List<String> texts = parse(parser, FIELD, lang);

            assertTrue(lang + ": " + texts, texts.contains("x"));
            assertFalse(lang + ": " + texts, texts.contains("新型コロナ"));
            // The small tsu is excluded in every language.
            assertFalse(lang + ": " + texts, texts.contains("っ"));
            assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.SOKUON_CHOUON_ONLY));
            assertEquals(1, parser.getDegradedChunkCount(CompoundDegradation.NO_PART_OF_SPEECH));
        }
    }

    @Test
    public void test_unsupportedLanguage_fallsBackToKuromojiWithoutTheRulesOfJapanese() throws Exception {
        final DefaultContentsParser parser = new DefaultContentsParser();

        final List<String> texts = parse(parser, FIELD, "xx");

        assertTrue(texts.toString(), texts.containsAll(List.of("新型コロナ", "x")));
        assertFalse(texts.toString(), texts.contains("なかっ"));
        assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.INFLECTION_FORM));
    }

    @Test
    public void test_japaneseWithStandardTokenizer_keepsTheRulesOfJapanese() throws Exception {
        final DefaultContentsParser parser = new DefaultContentsParser();

        final List<String> texts = parse(parser, STANDARD_FIELD, "ja");

        assertFalse(texts.toString(), texts.contains("x"));
        assertFalse(texts.toString(), texts.contains("新型コロナ"));
        assertTrue(parser.getExcludedFragmentCount(FragmentExclusion.ALPHANUMERIC_SHORT) > 0);
        assertTrue(parser.getExcludedFragmentCount(FragmentExclusion.SINGLE_KANA) > 0);
        assertEquals(1, parser.getDegradedChunkCount(CompoundDegradation.NO_PART_OF_SPEECH));
        assertEquals(0, parser.getCompoundWordCount());
    }

    @Test
    public void test_englishWithKuromoji_usesTheAttributesOfTheTokenizer() throws Exception {
        final DefaultContentsParser parser = new DefaultContentsParser();

        final List<String> texts = parse(parser, KUROMOJI_FIELD, "en");

        assertTrue(texts.toString(), texts.containsAll(List.of("新型コロナ", "x")));
        assertFalse(texts.toString(), texts.contains("なかっ"));
        assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.INFLECTION_FORM));
    }

    private static void addContentsAnalyzerMapping(final SuggestSettings settings, final String field, final String contentsAnalyzer) {
        final Map<String, Object> mapping = new HashMap<>();
        mapping.put(FieldNames.ANALYZER_SETTINGS_TYPE, AnalyzerSettings.FIELD_ANALYZER_MAPPING);
        mapping.put(FieldNames.ANALYZER_SETTINGS_FIELD_NAME, field);
        mapping.put(FieldNames.ANALYZER_SETTINGS_CONTENTS_ANALYZER, contentsAnalyzer);
        server.client()
                .prepareIndex()
                .setIndex(settings.analyzer().getAnalyzerSettingsIndexName())
                .setSource(mapping)
                .setRefreshPolicy(WriteRequest.RefreshPolicy.WAIT_UNTIL)
                .execute()
                .actionGet();
    }

    private static List<String> parse(final DefaultContentsParser parser, final String field, final String lang) throws IOException {
        final Map<String, Object> document = new HashMap<>();
        document.put(field, TEXT);
        if (lang != null) {
            document.put("lang", lang);
        }
        final ReadingConverter converter = new ReadingConverter() {
            @Override
            public void init() {
            }

            @Override
            public List<String> convert(final String text, final String field, final String... langs) {
                return new ArrayList<>(List.of(text));
            }
        };
        return parser
                .parseDocument(document, new String[] { field }, new String[] { "label" }, "role", "lang", converter, converter,
                        new NormalizerChain(), analyzer)
                .stream()
                .map(SuggestItem::getText)
                .collect(Collectors.toList());
    }
}
