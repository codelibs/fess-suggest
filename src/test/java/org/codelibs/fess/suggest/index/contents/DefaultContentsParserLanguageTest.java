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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.analysis.SuggestAnalyzer;
import org.codelibs.fess.suggest.analysis.TokenizerStageResult;
import org.codelibs.fess.suggest.converter.ReadingConverter;
import org.codelibs.fess.suggest.entity.SuggestItem;
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.InflectionUndetermined;
import org.codelibs.fess.suggest.normalizer.NormalizerChain;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Unit tests of the combinations of the language of a document and the abilities of the analyzer: the language selects the rules of the
 * language, and the attributes of the tokenizer stage decide the compound words and the inflected forms, whatever the language is.
 * The analyzer is a stub, so no OpenSearch is needed.
 */
public class DefaultContentsParserLanguageTest {

    private static final String[] JAPANESE_OR_UNSPECIFIED = { "ja", null, "" };

    private static final String[] OTHER_LANGUAGES = { "en", "ko", "xx" };

    /** Each word and its part of speech. The words are adjacent, so only the parts of speech separate the runs of nouns. */
    private static final String[][] WORDS = { { "ー", "助詞" }, { "a", "助詞" }, { "あ", "助詞" }, { "ゃんぴ", "助詞" }, { "なかっ", "形容詞-自立" },
            { "東京", "名詞-一般" }, { "大学", "名詞-一般" }, { "の", "助詞" }, { "ゃん", "名詞-一般" }, { "大会", "名詞-一般" } };

    private static final String[] PROPERTIES = { "fess.suggest.fragment.filter.enabled", "fess.suggest.fragment.inflection.enabled",
            "fess.suggest.fragment.latin.short.enabled", "fess.suggest.fragment.single.han.enabled", "fess.suggest.compound.enabled",
            "fess.suggest.compound.max.tokens", "fess.suggest.compound.max.length", "fess.suggest.compound.break.chars",
            "fess.suggest.compound.break.tokens", "fess.suggest.max.analyzed.content.length" };

    private final Map<String, String> originalProperties = new HashMap<>();

    @Before
    public void setUp() {
        for (final String name : PROPERTIES) {
            originalProperties.put(name, System.getProperty(name));
            System.clearProperty(name);
        }
    }

    @After
    public void tearDown() {
        for (final String name : PROPERTIES) {
            final String original = originalProperties.get(name);
            if (original == null) {
                System.clearProperty(name);
            } else {
                System.setProperty(name, original);
            }
        }
    }

    // ---- The tokenizer gives the part of speech ----

    @Test
    public void test_japaneseOrUnspecified_withPartOfSpeech() throws Exception {
        for (final String lang : JAPANESE_OR_UNSPECIFIED) {
            final DefaultContentsParser parser = new DefaultContentsParser();

            // ゃん大会 is dropped by the head rule.
            assertEquals(lang, List.of("東京", "大学", "大会", "東京大学"), parse(parser, stubWithPartOfSpeech(), lang));
            assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.INFLECTION_FORM));
            assertEquals(3, parser.getExcludedFragmentCount(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD));
        }
    }

    @Test
    public void test_otherLanguages_withPartOfSpeech() throws Exception {
        for (final String lang : OTHER_LANGUAGES) {
            final DefaultContentsParser parser = new DefaultContentsParser();

            // The compound words and the inflected forms are judged, but the rules of Japanese are not applied.
            assertEquals(lang, List.of("a", "あ", "ゃんぴ", "東京", "大学", "の", "ゃん", "大会", "東京大学", "ゃん大会"),
                    parse(parser, stubWithPartOfSpeech(), lang));
            assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.INFLECTION_FORM));
            assertEquals(1, parser.getExcludedFragmentCount(FragmentExclusion.SOKUON_CHOUON_ONLY));
            assertEquals(0, parser.getExcludedFragmentCount(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD));
        }
    }

    // ---- The tokenizer gives no part of speech ----

    @Test
    public void test_japaneseOrUnspecified_withoutPartOfSpeech() throws Exception {
        for (final String lang : JAPANESE_OR_UNSPECIFIED) {
            final DefaultContentsParser parser = new DefaultContentsParser();

            assertEquals(lang, List.of("なかっ", "東京", "大学", "大会"), parse(parser, stubWithEmptyStage(), lang));
            assertEquals(1, parser.getDegradedChunkCount(CompoundDegradation.NO_PART_OF_SPEECH));
            assertEquals(1, parser.getInflectionUndeterminedChunkCount(InflectionUndetermined.NO_PART_OF_SPEECH));
        }
    }

    @Test
    public void test_otherLanguages_withoutPartOfSpeech() throws Exception {
        for (final String lang : OTHER_LANGUAGES) {
            final DefaultContentsParser parser = new DefaultContentsParser();

            assertEquals(lang, List.of("a", "あ", "ゃんぴ", "なかっ", "東京", "大学", "の", "ゃん", "大会"), parse(parser, stubWithEmptyStage(), lang));
            assertEquals(1, parser.getDegradedChunkCount(CompoundDegradation.NO_PART_OF_SPEECH));
            assertEquals(1, parser.getInflectionUndeterminedChunkCount(InflectionUndetermined.NO_PART_OF_SPEECH));
        }
    }

    // ---- Requests ----

    @Test
    public void test_requestsDoNotDependOnTheLanguage() throws Exception {
        for (final String lang : new String[] { "ja", null, "", "en", "ko", "xx" }) {
            final StubAnalyzer analyzer = stubWithPartOfSpeech();

            parse(new DefaultContentsParser(), analyzer, lang);

            assertEquals(lang, List.of("analyze", "analyzeAndReading", "analyzeTokenizerStage"), analyzer.requests);
        }
    }

    // ---- A document whose language field is a list, as one saved in the administration screen ----

    @Test
    public void test_languageAsList() throws Exception {
        final List<SuggestItem> items = parseItems(new DefaultContentsParser(), stubWithPartOfSpeech(), List.of("ko"));

        assertEquals(parse(new DefaultContentsParser(), stubWithPartOfSpeech(), "ko"),
                items.stream().map(SuggestItem::getText).collect(Collectors.toList()));
        for (final SuggestItem item : items) {
            assertEquals(List.of("ko"), List.of(item.getLanguages()));
        }
    }

    @Test
    public void test_languageAsEmptyList() throws Exception {
        for (final SuggestItem item : parseItems(new DefaultContentsParser(), stubWithPartOfSpeech(), List.of())) {
            assertEquals(0, item.getLanguages().length);
        }
    }

    @Test
    public void test_languageListWithNull() throws Exception {
        for (final SuggestItem item : parseItems(new DefaultContentsParser(), stubWithPartOfSpeech(), Arrays.asList(null, "ko"))) {
            assertEquals(List.of("ko"), List.of(item.getLanguages()));
        }
    }

    // ---- Analyzers that cannot give the tokenizer stage ----

    @Test
    public void test_analyzerWithoutTokenizerStage() throws Exception {
        // An analyzer of a user that implements only the methods without a default.
        final SuggestAnalyzer analyzer = new SuggestAnalyzer() {
            @Override
            public List<AnalyzeToken> analyze(final String text, final String field, final String lang) {
                return finalTokens();
            }

            @Override
            public List<AnalyzeToken> analyzeAndReading(final String text, final String field, final String lang) {
                return finalTokens();
            }
        };
        final DefaultContentsParser parser = new DefaultContentsParser();

        assertEquals(List.of("なかっ", "東京", "大学", "大会"), parse(parser, analyzer, "ja"));
        assertEquals(List.of("a", "あ", "ゃんぴ", "なかっ", "東京", "大学", "の", "ゃん", "大会"), parse(parser, analyzer, "en"));
        assertEquals(2, parser.getDegradedChunkCount(CompoundDegradation.STAGE_UNAVAILABLE));
        assertEquals(2, parser.getInflectionUndeterminedChunkCount(InflectionUndetermined.STAGE_UNAVAILABLE));
    }

    @Test
    public void test_tokenizerStageIsNull() throws Exception {
        final DefaultContentsParser parser = new DefaultContentsParser();

        assertEquals(List.of("なかっ", "東京", "大学", "大会"), parse(parser, new StubAnalyzer(() -> null), "ja"));
        assertEquals(List.of("a", "あ", "ゃんぴ", "なかっ", "東京", "大学", "の", "ゃん", "大会"), parse(parser, new StubAnalyzer(() -> null), "ko"));
        assertEquals(2, parser.getDegradedChunkCount(CompoundDegradation.STAGE_UNAVAILABLE));
    }

    @Test
    public void test_tokenizerStageThrows() throws Exception {
        final StubAnalyzer analyzer = new StubAnalyzer(() -> {
            throw new IllegalStateException("test");
        });
        final DefaultContentsParser parser = new DefaultContentsParser();

        assertEquals(List.of("なかっ", "東京", "大学", "大会"), parse(parser, analyzer, "ja"));
        assertEquals(List.of("a", "あ", "ゃんぴ", "なかっ", "東京", "大学", "の", "ゃん", "大会"), parse(parser, analyzer, "en"));
        assertEquals(2, parser.getDegradedChunkCount(CompoundDegradation.FAILURE));
        assertEquals(2, parser.getInflectionUndeterminedChunkCount(InflectionUndetermined.FAILURE));
    }

    // ---- Helpers ----

    /** The tokens of the final stage: the words without attributes. */
    private static List<AnalyzeToken> finalTokens() {
        return tokensOfWords(word -> Map.of());
    }

    private static List<AnalyzeToken> tokensOfWords(final Function<String[], Map<String, Object>> attributesOf) {
        final List<AnalyzeToken> tokens = new ArrayList<>();
        int offset = 0;
        for (final String[] word : WORDS) {
            final String term = word[0];
            tokens.add(new AnalyzeToken(term, tokens.size(), offset, offset + term.length(), 1, "word", attributesOf.apply(word)));
            offset += term.length();
        }
        return tokens;
    }

    private static StubAnalyzer stubWithPartOfSpeech() {
        final List<AnalyzeToken> stageTokens =
                tokensOfWords(word -> Map.of("partOfSpeech", word[1], "inflectionForm", "連用タ接続", "reading", word[0]));
        final String charFilteredText = stageTokens.stream().map(AnalyzeToken::getTerm).collect(Collectors.joining());
        return new StubAnalyzer(() -> new TokenizerStageResult(stageTokens, charFilteredText));
    }

    /** The tokenizer stage of a tokenizer without the part of speech has no token. */
    private static StubAnalyzer stubWithEmptyStage() {
        return new StubAnalyzer(() -> new TokenizerStageResult(List.of(), "text"));
    }

    private static List<String> parse(final DefaultContentsParser parser, final SuggestAnalyzer analyzer, final String lang)
            throws IOException {
        return parseItems(parser, analyzer, lang).stream().map(SuggestItem::getText).collect(Collectors.toList());
    }

    private static List<SuggestItem> parseItems(final DefaultContentsParser parser, final SuggestAnalyzer analyzer, final Object lang) {
        final Map<String, Object> document = new HashMap<>();
        document.put("content", "text");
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
        return parser.parseDocument(document, new String[] { "content" }, new String[] { "label" }, "role", "lang", converter, converter,
                new NormalizerChain(), analyzer);
    }

    /** Returns the words for every text, and records the requests. */
    private static class StubAnalyzer implements SuggestAnalyzer {

        private final Supplier<TokenizerStageResult> stage;

        final List<String> requests = new ArrayList<>();

        StubAnalyzer(final Supplier<TokenizerStageResult> stage) {
            this.stage = stage;
        }

        @Override
        public List<AnalyzeToken> analyze(final String text, final String field, final String lang) {
            requests.add("analyze");
            return finalTokens();
        }

        @Override
        public List<AnalyzeToken> analyzeAndReading(final String text, final String field, final String lang) {
            requests.add("analyzeAndReading");
            return finalTokens();
        }

        @Override
        public TokenizerStageResult analyzeTokenizerStage(final String text, final String field, final String lang) {
            requests.add("analyzeTokenizerStage");
            return stage.get();
        }
    }
}
