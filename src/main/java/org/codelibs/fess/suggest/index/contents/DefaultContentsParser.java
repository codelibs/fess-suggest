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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.fess.suggest.analysis.SuggestAnalyzer;
import org.codelibs.fess.suggest.analysis.TokenizerStageResult;
import org.codelibs.fess.suggest.converter.ReadingConverter;
import org.codelibs.fess.suggest.entity.SuggestItem;
import org.codelibs.fess.suggest.exception.SuggesterException;
import org.codelibs.fess.suggest.index.contents.querylog.QueryLog;
import org.codelibs.fess.suggest.normalizer.Normalizer;
import org.codelibs.fess.suggest.util.LogRateLimiter;
import org.codelibs.fess.suggest.util.SuggestUtil;
import org.codelibs.fesen.opensearch.OpenSearchStatusException;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * DefaultContentsParser is an implementation of the ContentsParser interface.
 * It provides methods to parse search words, query logs, and documents into SuggestItem objects.
 *
 * <p>This class uses various utilities such as ReadingConverter, Normalizer, and SuggestAnalyzer
 * to process and analyze the input data.</p>
 *
 * <p>It also handles the exclusion of search words based on certain criteria and manages the
 * maximum length of analyzed content.</p>
 *
 * <p>Methods in this class may throw SuggesterException in case of failures during the parsing process.</p>
 *
 * <h2>Compound words</h2>
 * <p>{@link #parseDocument} adds, besides the one-candidate-per-token items, one item for each maximal run of
 * adjacent nouns (for example {@code 新型コロナ}). The run is detected from the tokenizer stage of the analyzer
 * ({@link SuggestAnalyzer#analyzeTokenizerStage}), using the part of speech and the offsets of the tokens.
 * Only runs of 2 to {@code fess.suggest.compound.max.tokens} tokens whose surface is at most
 * {@code fess.suggest.compound.max.length} characters are used, and sub-sequences of a longer run are not generated.
 * A compound word that cannot be confirmed to exist in the char-filtered text is not generated.</p>
 *
 * <p>Words with numbers (for example {@code iphone17}, {@code 令和8年}) are extracted apart from the compound words of nouns, so that
 * those are not changed. In addition to the target nouns, a run has the numbers of ASCII digits and {@code 年} / {@code 年度} / {@code 年代} just
 * after them, and only a run that has such a number and a token other than numbers and symbols (including the long vowel marks) is used.
 * Prices, ranges, dates below the year, and numbers with counters are excluded. A failure of one of the two extractions keeps the words
 * of the other.</p>
 *
 * <p>System properties:</p>
 * <ul>
 * <li>{@code fess.suggest.compound.enabled}: {@code false} stops the generation. The additional analysis request (the tokenizer stage)
 * is stopped only when the exclusion of the inflected adjectives ({@code fess.suggest.fragment.inflection.enabled}) is also disabled,
 * because both use the same request. Default {@code true}. <strong>The default is provisional: it must not be fixed as the production default
 * until it is evaluated in the real environment (performance, quality, and how to apply or stop it).</strong>
 * Any value other than {@code true} (ignoring case) disables the feature.</li>
 * <li>{@code fess.suggest.compound.max.tokens}: the maximum number of tokens in a compound word. Default 5.
 * A value less than 2 (a compound word needs at least 2 tokens), or an invalid value, falls back to the default.</li>
 * <li>{@code fess.suggest.compound.max.length}: the maximum number of characters in a compound word. Default 20,
 * and a value larger than 30 is rounded down to 30. A value of 0 or less, or an invalid value, falls back to the default.</li>
 * <li>{@code fess.suggest.compound.break.chars}: the break characters, each code point of the value is one break character.
 * A token whose surface has a break character is a break token: it is not put in any run, and it ends the run before it, so
 * a compound word never contains a break character and never spans a break token. Default (the property is not set): the
 * brackets {@code ()[]{}<>} and their full-width and Japanese forms ({@code （）［］｛｝＜＞〈〉《》「」『』【】〔〕}), because the tokenizer gives
 * the ASCII brackets a target part of speech and they join sentences into noises like {@code 公表(出典}. An empty value means
 * no break character. Any other value is used as it is (not merged with the default). It accepts any string, so there is no
 * invalid value.</li>
 * <li>{@code fess.suggest.compound.break.tokens}: the break tokens, a comma-separated list of surfaces. A token whose surface is
 * exactly equal to one of them (case-sensitive, not a partial match) is a break token, which is treated like a token that has a break
 * character. Default (the property is not set): {@code ら}, because the tokenizer gives the plural suffix {@code ら} the same part of
 * speech as the suffixes that make a compound word ({@code 選} of {@code 大統領選}), and it makes noises like {@code 研究者ら}. Each element is
 * stripped and an empty element is ignored, so an element cannot have a comma or a leading or trailing space. An empty value means
 * no break token. Any other value is used as it is (not merged with the default), for example {@code ら,たち,等}. It accepts any
 * string, so there is no invalid value.</li>
 * </ul>
 *
 * <p>If the compound words cannot be generated for a chunk of text, the chunk falls back to the one-candidate-per-token items
 * without throwing an exception. The number of chunks that produced compound words, the number of the generated compound words,
 * and the number of fallback chunks per cause are kept in this instance (see {@link CompoundDegradation}).
 * A chunk is counted once for each cause it hits, so the counts of the causes can exceed the number of the chunks.</p>
 *
 * <p>Warnings: a warning is logged for {@link CompoundDegradation#STAGE_UNAVAILABLE}, {@link CompoundDegradation#INVALID_OFFSET}
 * and {@link CompoundDegradation#TEXT_MISMATCH}, aggregated for each field of a document, and a warning is logged for
 * {@link CompoundDegradation#FAILURE} when it happens. The two kinds of warnings are limited separately to once per minute
 * for each instance (the suppressed ones are logged at debug level), so that a frequent cause does not hide the other.
 * {@link CompoundDegradation#OVER_LIMIT} is a designed limit and is only counted and logged at debug level.
 * {@link CompoundDegradation#NO_PART_OF_SPEECH} is normal for a non-Japanese analyzer, so it is not a warning, but an info
 * summary of the counts is logged at most once per minute (the suppressed ones at debug level): if it keeps appearing in a
 * Japanese (Kuromoji) environment, the part of speech is not obtained and no compound word is generated.</p>
 *
 * <h2>Fragment filter</h2>
 * <p>{@link #parseDocument} does not make a candidate of a meaningless fragment (a token). A fragment is excluded when it consists only of
 * the small tsu and the long vowel marks ({@code ッ っ ー ｰ ｯ}), or has no letter or digit (a symbol, an emoji), whatever the language is.
 * When the language of the document is not set or is {@code ja}, a single ASCII letter or digit, and a single hiragana or katakana
 * are also excluded, and so is a fragment or a compound word that starts with a small kana or a long vowel mark (for example {@code
 * ゃんぴおんず}, which lacks its head). A word that starts with {@code ん} is kept, because some proper nouns do. The search words ({@link
 * #parseSearchWords} and the words of the query logs, {@link #parseQueryLog}) are excluded only by the first two rules (not by
 * length or by the head), so that the history of searches such as {@code ai} and {@code 月} is kept. A query log field whose words
 * are all excluded makes no item. The symbol tokens and the tokens that consist only of the small tsu and the long vowel marks at
 * both ends of a compound word are removed.</p>
 *
 * <p>System properties:</p>
 * <ul>
 * <li>{@code fess.suggest.fragment.filter.enabled}: {@code false} disables all the rules above (the behavior before the filter). Default
 * {@code true}. Any value other than {@code true} (ignoring case) is {@code false}.</li>
 * <li>{@code fess.suggest.fragment.inflection.enabled}: {@code false} keeps the inflected forms of the adjectives (for example
 * {@code なかっ}, {@code 大き}, {@code 難し}, which are not words) as candidates. Default {@code true}. <strong>The default is provisional: the
 * production default is fixed by the evaluation in the real environment.</strong> It does not depend on the filter and the compound
 * word properties, but it uses the tokenizer stage like the compound words: for each chunk, the tokens of the final stage are matched with
 * the tokens of the tokenizer stage by the offsets in the chunk, and a token is excluded when the tokenizer stage says that it is a
 * {@code 形容詞-自立} whose inflection form is not {@code 基本形}. If the tokenizer stage cannot be used for a chunk (not available,
 * an exception, no part of speech), no token of the chunk is excluded for this reason. Any value other than {@code true}
 * (ignoring case) is {@code false}.</li>
 * <li>{@code fess.suggest.fragment.latin.short.enabled}: {@code true} also excludes the fragments that consist of 2 ASCII letters or digits
 * (for example {@code jp}, and also {@code ai}). Default {@code false}. It is effective only when the filter is enabled.</li>
 * <li>{@code fess.suggest.fragment.single.han.enabled}: {@code true} also excludes a single han character (for example {@code 月}).
 * Default {@code false}. It is effective only when the filter is enabled.</li>
 * </ul>
 *
 * <p>The number of the excluded fragments for each reason is kept in this instance (see {@link FragmentExclusion}), and so is the number of
 * the chunks for which the inflected forms could not be judged (see {@link InflectionUndetermined}).
 * The excluded words are never logged.</p>
 *
 * <p>Usage example:</p>
 * <pre>
 * {@code
 * DefaultContentsParser parser = new DefaultContentsParser();
 * SuggestItem item = parser.parseSearchWords(words, readings, fields, tags, roles, score, readingConverter, normalizer, analyzer, langs);
 * }
 * </pre>
 *
 * @see ContentsParser
 * @see SuggestItem
 * @see ReadingConverter
 * @see Normalizer
 * @see SuggestAnalyzer
 */
public class DefaultContentsParser implements ContentsParser {

    private static final Logger logger = LogManager.getLogger(DefaultContentsParser.class);

    private static final String PART_OF_SPEECH_ATTRIBUTE = "partOfSpeech";

    private static final String READING_ATTRIBUTE = "reading";

    private static final String INFLECTION_FORM_ATTRIBUTE = "inflectionForm";

    /** The part of speech of the adjectives that have the inflected forms that are not words (なかっ, 大き, 難し). */
    private static final String INDEPENDENT_ADJECTIVE = "形容詞-自立";

    /** The inflection form of the dictionary form, which is a word (大きい). */
    private static final String BASIC_FORM = "基本形";

    /** Exact match with the part of speech given by the tokenizer. Includes the adjectival-noun stems (名詞-形容動詞語幹, e.g. 健康 in 健康診断). Numbers, counters and non-nouns are not included. */
    private static final Set<String> COMPOUND_PARTS_OF_SPEECH = Set.of("名詞-一般", "名詞-サ変接続", "名詞-固有名詞-一般", "名詞-固有名詞-人名-一般", "名詞-固有名詞-人名-姓",
            "名詞-固有名詞-人名-名", "名詞-固有名詞-組織", "名詞-固有名詞-地域-一般", "名詞-固有名詞-地域-国", "名詞-接尾-一般", "名詞-接尾-サ変接続", "名詞-接尾-地域", "名詞-形容動詞語幹");

    /** The part of speech of the numbers, both of digits and of kanji numerals. */
    private static final String NUMBER = "名詞-数";

    /** The prefix of the parts of speech of the suffixes, including the counters. */
    private static final String SUFFIX_PREFIX = "名詞-接尾";

    private static final String COUNTER = "名詞-接尾-助数詞";

    /** The only counter that can follow a model number (G7版), because it does not count the number. */
    private static final String VERSION = "版";

    /** The only suffixes that are joined with a number. */
    private static final Set<String> YEAR_SUFFIXES = Set.of("年", "年度", "年代");

    /**
     * The currencies written before an amount, in upper case (the case is ignored). Checked by the surface, because the part of speech
     * varies. The full-width yen sign is not converted by the char filter.
     */
    private static final Set<String> CURRENCIES_BEFORE_NUMBER = Set.of("¥", "￥", "$", "＄", "€", "JPY", "USD", "EUR");

    /**
     * The currencies written after an amount, in upper case. Checked by the surface, because some are not suffixes (ユーロ, JPY).
     * The dollars are listed by name, not matched by the ending, which would take アイドル for a currency.
     */
    private static final Set<String> CURRENCIES_AFTER_NUMBER = Set.of("円", "ドル", "米ドル", "香港ドル", "カナダドル", "シンガポールドル", "オーストラリアドル", "バミューダドル",
            "ケイマンドル", "ユーロ", "￥", "$", "＄", "€", "JPY", "USD", "EUR", "YEN");

    /** The dollar as its own token after a country or its code (台湾ドル, US$). */
    private static final Set<String> DOLLARS_AFTER_QUALIFIER = Set.of("ドル", "$", "＄");

    /** The words before a dollar that are not a country by the part of speech: the codes, and 新 of 新台湾ドル. */
    private static final Set<String> DOLLAR_QUALIFIERS = Set.of("US", "NZ", "HK", "新");

    private static final String COUNTRY = "名詞-固有名詞-地域-国";

    /**
     * The units of a date below the year, checked by the surface because 月 is not a suffix. A token that only starts with 月 is also the
     * unit, because the tokenizer can join it with the next character (月利 of 12月利用分).
     */
    private static final String MONTH = "月";

    private static final String DAY = "日";

    /** The symbols of a range. The words with numbers are cut at them (2020年～2025年), because some are a target part of speech. */
    private static final String RANGE_SYMBOLS = "〜~～";

    /** The symbols that make numbers a date or a range, so that a part of them would have another meaning. */
    private static final String DATE_AND_RANGE_SYMBOLS = "/／" + RANGE_SYMBOLS;

    /** The long vowel marks written instead of a hyphen (03ー1234). They are letters, but are symbols between numbers. */
    private static final String LONG_VOWEL_MARKS = "ーｰ";

    /** The punctuations that separate numbers, as a white space does. */
    private static final Set<String> NUMBER_SEPARATING_PUNCTUATIONS = Set.of("、", "。");

    /** The brackets: ASCII ones and the full-width and Japanese ones. Used when the break chars property is not set. */
    private static final String DEFAULT_COMPOUND_BREAK_CHARS = "()[]{}<>（）［］｛｝＜＞〈〉《》「」『』【】〔〕";

    /** The plural suffix. Used when the break tokens property is not set. */
    private static final String DEFAULT_COMPOUND_BREAK_TOKENS = "ら";

    private static final int DEFAULT_COMPOUND_MAX_TOKENS = 5;

    /** A compound word consists of at least 2 tokens, so a smaller max would disable the feature without saying so. */
    private static final int MIN_COMPOUND_MAX_TOKENS = 2;

    private static final int DEFAULT_COMPOUND_MAX_LENGTH = 20;

    /** Same as the max of the content_length_filter of the contents analyzers. */
    private static final int COMPOUND_MAX_LENGTH_LIMIT = 30;

    /** Interval of the warning logs of the compound word generation, to avoid flooding the log. */
    private static final long COMPOUND_WARN_INTERVAL_MILLIS = 60_000L;

    /**
     * The causes why compound words are not generated for a chunk of text (the chunk falls back to the fragments only).
     */
    public enum CompoundDegradation {
        /**
         * {@code analyzeTokenizerStage} returned null: not supported, the text is too long, the analysis failed,
         * or the response lacks the tokenizer stage or the char-filtered text. The cause is logged by the analyzer at debug level.
         */
        STAGE_UNAVAILABLE,
        /** The tokenizer provides no part of speech (e.g. a non-Japanese analyzer) or no token. This is normal for such an analyzer. */
        NO_PART_OF_SPEECH,
        /** A token has an invalid offset (not {@code 0 <= start < end}, or overlapping the previous token). */
        INVALID_OFFSET,
        /** The surface of a compound word is not contained in the char-filtered text. */
        TEXT_MISMATCH,
        /** A run of nouns exceeds the max number of tokens or the max length. This is a designed limit, not a failure. */
        OVER_LIMIT,
        /** An exception was thrown while generating compound words. */
        FAILURE
    }

    /**
     * The reasons why a fragment (or a search word) is not made a candidate.
     */
    public enum FragmentExclusion {
        /** The word consists only of the small tsu and the long vowel marks ({@code ッ っ ー ｰ ｯ}). */
        SOKUON_CHOUON_ONLY,
        /** The word has no letter or digit (a symbol, an emoji). */
        SYMBOL_ONLY,
        /** A single ASCII letter or digit, or 2 of them when {@code fess.suggest.fragment.latin.short.enabled} is true. */
        ALPHANUMERIC_SHORT,
        /** A single hiragana or katakana. */
        SINGLE_KANA,
        /** A single han character. Only when {@code fess.suggest.fragment.single.han.enabled} is true. */
        SINGLE_HAN,
        /** A word that starts with a small kana or a long vowel mark. Only documents (fragments and compound words). */
        SMALL_KANA_OR_CHOUON_HEAD,
        /** An inflected form of a {@code 形容詞-自立} (not the basic form), such as {@code なかっ}. Only documents, and only when {@code fess.suggest.fragment.inflection.enabled} is true. */
        INFLECTION_FORM
    }

    /**
     * The causes why the inflected forms could not be judged for a chunk of text. No token of the chunk is excluded for the inflection form.
     */
    public enum InflectionUndetermined {
        /** {@code analyzeTokenizerStage} returned null. The cause is logged by the analyzer at debug level. */
        STAGE_UNAVAILABLE,
        /** An exception was thrown by {@code analyzeTokenizerStage}. */
        FAILURE,
        /** The tokenizer stage has no token (the tokenizer provides no part of speech, e.g. a non-Japanese analyzer). */
        NO_PART_OF_SPEECH
    }

    /** The small tsu and the long vowel marks. The long vowel mark is a letter, so it is not excluded by the symbol rule. */
    private static final Set<Integer> SOKUON_CHOUON_CODE_POINTS = Set.of((int) 'ッ', (int) 'っ', (int) 'ー', (int) 'ｰ', (int) 'ｯ');

    /** The small kana and the long vowel marks. A Japanese word does not start with them. */
    private static final Set<Integer> SMALL_KANA_AND_CHOUON_CODE_POINTS =
            "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮーｧｨｩｪｫｯｬｭｮｰ".codePoints().boxed().collect(Collectors.toUnmodifiableSet());

    private final int maxAnalyzedContentLength;

    private final boolean fragmentFilterEnabled;

    private final boolean latinShortEnabled;

    private final boolean singleHanEnabled;

    private final boolean inflectionEnabled;

    private final boolean compoundEnabled;

    private final int compoundMaxTokens;

    private final int compoundMaxLength;

    /** The code points of the break characters. Read once, so that a token is checked without scanning the property again. */
    private final Set<Integer> compoundBreakCodePoints;

    /** The surfaces of the break tokens. Read once, like the break characters. */
    private final Set<String> compoundBreakTokens;

    /** The number of the fragments of documents excluded by the fragment filter. Shared by the parallel streams, so it is atomic. */
    private final Map<FragmentExclusion, AtomicLong> excludedFragmentCounts = new EnumMap<>(FragmentExclusion.class);

    /** The number of the search words (of the search words and the query logs) excluded by the fragment filter. Only the rules independent of the language are used. */
    private final Map<FragmentExclusion, AtomicLong> excludedSearchWordCounts = new EnumMap<>(FragmentExclusion.class);

    /** The number of the chunks for which the inflected forms could not be judged. */
    private final Map<InflectionUndetermined, AtomicLong> inflectionUndeterminedChunkCounts = new EnumMap<>(InflectionUndetermined.class);

    private final AtomicLong compoundAnalyzedChunkCount = new AtomicLong();

    private final AtomicLong compoundChunkCount = new AtomicLong();

    private final AtomicLong compoundWordCount = new AtomicLong();

    private final Map<CompoundDegradation, AtomicLong> degradedChunkCounts = new EnumMap<>(CompoundDegradation.class);

    private final LogRateLimiter degradationWarnLimiter = new LogRateLimiter(COMPOUND_WARN_INTERVAL_MILLIS);

    private final LogRateLimiter failureWarnLimiter = new LogRateLimiter(COMPOUND_WARN_INTERVAL_MILLIS);

    private final LogRateLimiter noPartOfSpeechInfoLimiter = new LogRateLimiter(COMPOUND_WARN_INTERVAL_MILLIS);

    /**
     * Constructor.
     */
    public DefaultContentsParser() {
        maxAnalyzedContentLength = Integer.getInteger("fess.suggest.max.analyzed.content.length", 1000);
        fragmentFilterEnabled = Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.filter.enabled", "true"));
        // The optional rules extend the filter, so they are meaningless without it.
        latinShortEnabled = fragmentFilterEnabled && Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.latin.short.enabled"));
        singleHanEnabled = fragmentFilterEnabled && Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.single.han.enabled"));
        // The default is provisional until it is evaluated in the real environment.
        inflectionEnabled = Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.inflection.enabled", "true"));
        compoundEnabled = Boolean.parseBoolean(System.getProperty("fess.suggest.compound.enabled", "true"));
        compoundMaxTokens = atLeastOrDefault(Integer.getInteger("fess.suggest.compound.max.tokens", DEFAULT_COMPOUND_MAX_TOKENS),
                MIN_COMPOUND_MAX_TOKENS, DEFAULT_COMPOUND_MAX_TOKENS);
        compoundMaxLength = Math.min(atLeastOrDefault(Integer.getInteger("fess.suggest.compound.max.length", DEFAULT_COMPOUND_MAX_LENGTH),
                1, DEFAULT_COMPOUND_MAX_LENGTH), COMPOUND_MAX_LENGTH_LIMIT);
        compoundBreakCodePoints = System.getProperty("fess.suggest.compound.break.chars", DEFAULT_COMPOUND_BREAK_CHARS)
                .codePoints()
                .boxed()
                .collect(Collectors.toUnmodifiableSet());
        compoundBreakTokens = parseBreakTokens(System.getProperty("fess.suggest.compound.break.tokens", DEFAULT_COMPOUND_BREAK_TOKENS));
        for (final CompoundDegradation cause : CompoundDegradation.values()) {
            degradedChunkCounts.put(cause, new AtomicLong());
        }
        for (final InflectionUndetermined cause : InflectionUndetermined.values()) {
            inflectionUndeterminedChunkCounts.put(cause, new AtomicLong());
        }
        for (final FragmentExclusion reason : FragmentExclusion.values()) {
            excludedFragmentCounts.put(reason, new AtomicLong());
            excludedSearchWordCounts.put(reason, new AtomicLong());
        }
    }

    private static Set<String> parseBreakTokens(final String value) {
        return Arrays.stream(value.split(","))
                .map(String::strip)
                .filter(surface -> !surface.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static int atLeastOrDefault(final int value, final int min, final int defaultValue) {
        return value >= min ? value : defaultValue;
    }

    /**
     * Returns the number of chunks of text for which the generation of compound words was tried.
     *
     * @return the number of chunks
     */
    public long getCompoundAnalyzedChunkCount() {
        return compoundAnalyzedChunkCount.get();
    }

    /**
     * Returns the number of chunks of text for which at least one compound word was generated.
     *
     * @return the number of chunks
     */
    public long getCompoundChunkCount() {
        return compoundChunkCount.get();
    }

    /**
     * Returns the total number of the generated compound words.
     *
     * @return the number of compound words
     */
    public long getCompoundWordCount() {
        return compoundWordCount.get();
    }

    /**
     * Returns the number of chunks of text that fell back to the fragments only, for the given cause.
     * A chunk is counted once for each cause it hits.
     *
     * @param cause the cause
     * @return the number of chunks
     */
    public long getDegradedChunkCount(final CompoundDegradation cause) {
        return degradedChunkCounts.get(cause).get();
    }

    /**
     * Returns the number of the fragments (and, for {@link FragmentExclusion#SMALL_KANA_OR_CHOUON_HEAD}, compound words) of
     * documents that were not made candidates by the fragment filter, for the given reason.
     *
     * @param reason the reason
     * @return the number of fragments
     */
    public long getExcludedFragmentCount(final FragmentExclusion reason) {
        return excludedFragmentCounts.get(reason).get();
    }

    /**
     * Returns the number of the search words that were excluded by the fragment filter, for the given reason. It counts the words of
     * {@link #parseSearchWords} and {@link #parseQueryLog}.
     * Only {@link FragmentExclusion#SOKUON_CHOUON_ONLY} and {@link FragmentExclusion#SYMBOL_ONLY} are applied to the search words.
     *
     * @param reason the reason
     * @return the number of search words
     */
    public long getExcludedSearchWordCount(final FragmentExclusion reason) {
        return excludedSearchWordCounts.get(reason).get();
    }

    /**
     * Returns the number of chunks of text for which the inflected forms could not be judged, for the given cause.
     * No token of such a chunk is excluded as an inflected form.
     *
     * @param cause the cause
     * @return the number of chunks
     */
    public long getInflectionUndeterminedChunkCount(final InflectionUndetermined cause) {
        return inflectionUndeterminedChunkCounts.get(cause).get();
    }

    @Override
    public SuggestItem parseSearchWords(final String[] words, final String[][] readings, final String[] fields, final String[] tags,
            final String[] roles, final long score, final ReadingConverter readingConverter, final Normalizer normalizer,
            final SuggestAnalyzer analyzer, final String[] langs) {
        try {
            final List<String> wordsList = new ArrayList<>(words.length);
            final List<String[]> readingList = new ArrayList<>(words.length);

            for (int i = 0; i < words.length; i++) {
                if (isExcludeSearchword(words[i], fields != null && fields.length > 0 ? fields[0] : "", langs, analyzer)) {
                    continue;
                }

                final String word = normalizer.normalize(words[i], fields != null && fields.length > 0 ? fields[0] : "", langs);
                final List<String> l = readingConverter.convert(word, fields != null && fields.length > 0 ? fields[0] : "", langs);
                if (readings != null && readings.length > i && readings[i].length > 0) {
                    for (final String reading : readings[i]) {
                        if (!l.contains(reading)) {
                            l.add(reading);
                        }
                    }
                }

                wordsList.add(word);
                readingList.add(l.toArray(String[]::new));
            }
            if (wordsList.isEmpty()) {
                return null;
            }
            return new SuggestItem(wordsList.toArray(String[]::new), readingList.toArray(String[][]::new), fields, 0, score, -1, tags,
                    roles, langs, SuggestItem.Kind.QUERY);
        } catch (final IOException e) {
            throw new SuggesterException("Failed to create SuggestItem from search words.", e);
        }
    }

    @Override
    public List<SuggestItem> parseQueryLog(final QueryLog queryLog, final String[] fields, final String[] tagFieldNames,
            final String roleFieldName, final ReadingConverter readingConverter, final Normalizer normalizer) {
        final String queryString = queryLog.getQueryString();
        final String filterQueryString = queryLog.getFilterQueryString();

        final String[] tags = extractTags(tagFieldNames, tagFieldName -> {
            final List<String> results = new ArrayList<>(Arrays.asList(SuggestUtil.parseQuery(queryString, tagFieldName)));
            if (filterQueryString != null) {
                results.addAll(Arrays.asList(SuggestUtil.parseQuery(filterQueryString, tagFieldName)));
            }
            return results.toArray(new String[0]);
        });
        final String[] roles = extractRolesFromQueryLog(queryString, filterQueryString, roleFieldName);

        final List<SuggestItem> items = new ArrayList<>(fields.length);
        try {
            for (final String field : fields) {
                final String[] parsedWords = SuggestUtil.parseQuery(queryString, field);
                final List<String> words = new ArrayList<>(parsedWords.length);
                final List<String[]> readings = new ArrayList<>(parsedWords.length);
                for (final String parsedWord : parsedWords) {
                    // Before the reading is made, so that an excluded word has no reading and the readings stay aligned with the words.
                    if (isExcludedByFragmentFilter(parsedWord)) {
                        continue;
                    }
                    final String word = normalizer.normalize(parsedWord, field, "");
                    words.add(word);
                    readings.add(readingConverter.convert(word, field).toArray(String[]::new));
                }
                if (words.isEmpty()) {
                    continue;
                }

                items.add(new SuggestItem(words.toArray(String[]::new), readings.toArray(String[][]::new), new String[] { field }, 0, 1, -1,
                        tags, roles, null, SuggestItem.Kind.QUERY));
            }
        } catch (final IOException e) {
            throw new SuggesterException("Failed to create SuggestItem from query log.", e);
        }

        return items;
    }

    @Override
    public List<SuggestItem> parseDocument(final Map<String, Object> document, final String[] fields, final String[] tagFieldNames,
            final String roleFieldName, final String langFieldName, final ReadingConverter readingConverter,
            final ReadingConverter contentsReadingConverter, final Normalizer normalizer, final SuggestAnalyzer analyzer) {
        List<SuggestItem> items = null;
        final String[] tags = extractTags(tagFieldNames, tagFieldName -> getFieldValues(document, tagFieldName));
        final String[] roles = getFieldValues(document, roleFieldName);

        for (final String field : fields) {
            final Object textObj = document.get(field);
            if (textObj == null) {
                continue;
            }
            final String text = textObj.toString();
            final String lang = document.get(langFieldName) == null ? null : document.get(langFieldName).toString();

            // The chunk of each token is needed to match it with the tokenizer stage of the same chunk.
            final ChunkedTokens chunkedTokens = analyzeTextByChunk(analyzer, field, text, lang, false);
            final List<AnalyzeToken> tokens = chunkedTokens.tokens;
            List<AnalyzeToken> readingTokens = analyzeTextByChunk(analyzer, field, text, lang, true).tokens;
            if (readingTokens.size() != tokens.size()) {
                readingTokens = null;
            }

            // One request for each chunk, shared by the inflected forms and the compound words. The compound words are created here,
            // but added after the fragments below.
            final TokenizerStageOutcome stageOutcome =
                    analyzeTokenizerStages(analyzer, field, text, lang, tags, roles, readingConverter, contentsReadingConverter);
            final InflectedAdjectives inflectedAdjectives = stageOutcome.inflectedAdjectives;

            final Map<FragmentExclusion, Integer> excludedFragments = new EnumMap<>(FragmentExclusion.class);
            try {
                int chunkIndex = 0;
                for (int i = 0; i < tokens.size(); i++) {
                    while (chunkIndex + 1 < chunkedTokens.chunkStartIndices.size()
                            && chunkedTokens.chunkStartIndices.get(chunkIndex + 1) <= i) {
                        chunkIndex++;
                    }
                    final String word = tokens.get(i).getTerm();
                    if (StringUtil.isBlank(word)) {
                        continue;
                    }
                    // Skipped by continue only, so that the index of the readings of the other tokens does not change.
                    FragmentExclusion exclusion = fragmentFilterEnabled ? findFragmentExclusion(word, lang) : null;
                    if (exclusion == null && inflectedAdjectives.contains(chunkIndex, tokens.get(i))) {
                        exclusion = FragmentExclusion.INFLECTION_FORM;
                    }
                    if (exclusion != null) {
                        excludedFragments.merge(exclusion, 1, Integer::sum);
                        continue;
                    }
                    final String reading = readingTokens == null ? null : readingTokens.get(i).getTerm();
                    final SuggestItem item =
                            createDocumentItem(word, reading, field, lang, tags, roles, readingConverter, contentsReadingConverter);

                    if (items == null) {
                        items = new ArrayList<>(text.length() * fields.length / field.length());
                    }
                    items.add(item);
                }
            } catch (final IOException e) {
                throw new SuggesterException("Failed to create SuggestItem from the document.", e);
            }
            recordExcludedFragments(field, lang, excludedFragments);

            final List<SuggestItem> compoundItems = stageOutcome.compoundItems;
            if (!compoundItems.isEmpty()) {
                if (items == null) {
                    items = new ArrayList<>(compoundItems.size());
                }
                items.addAll(compoundItems);
            }
        }

        return items == null ? new ArrayList<>() : items;
    }

    /**
     * Finds the reason why the word is not made a candidate by the fragment filter. Call it only when the filter is enabled.
     * Characters are checked by code points, so that a surrogate pair is one character.
     * @param word The word, not blank
     * @param lang The language of the document, or null
     * @return The reason, or null if the word is kept
     */
    private FragmentExclusion findFragmentExclusion(final String word, final String lang) {
        final FragmentExclusion languageIndependentReason = findLanguageIndependentExclusion(word);
        if (languageIndependentReason != null) {
            return languageIndependentReason;
        }
        // The length and head rules are for the Japanese analysis. For another language, whether such a string is a word is unknown.
        final boolean japaneseOrUnspecified = lang == null || lang.isEmpty() || "ja".equals(lang);
        if (!japaneseOrUnspecified) {
            return null;
        }
        final int[] codePoints = word.codePoints().toArray();
        if (codePoints.length == 1) {
            final int codePoint = codePoints[0];
            if (isAsciiLetterOrDigit(codePoint)) {
                return FragmentExclusion.ALPHANUMERIC_SHORT;
            }
            final Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
            if (script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA) {
                return FragmentExclusion.SINGLE_KANA;
            }
            if (singleHanEnabled && script == Character.UnicodeScript.HAN) {
                return FragmentExclusion.SINGLE_HAN;
            }
        }
        if (startsWithSmallKanaOrChouon(word)) {
            return FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD;
        }
        if (latinShortEnabled && codePoints.length == 2
                && Arrays.stream(codePoints).allMatch(DefaultContentsParser::isAsciiLetterOrDigit)) {
            return FragmentExclusion.ALPHANUMERIC_SHORT;
        }
        return null;
    }

    /**
     * Finds the reason that is applied whatever the language is: only the small tsu and the long vowel marks, or no letter or digit.
     * An empty word consists only of them (vacuous truth), so it is excluded.
     */
    private FragmentExclusion findLanguageIndependentExclusion(final String word) {
        if (isSokuonChouonOnly(word)) {
            return FragmentExclusion.SOKUON_CHOUON_ONLY;
        }
        if (word.codePoints().noneMatch(Character::isLetterOrDigit)) {
            return FragmentExclusion.SYMBOL_ONLY;
        }
        return null;
    }

    // Such a word lacks its head (for example ゃんぴおんず of ちゃんぴおんず). ん is not included, because some proper nouns start with it.
    private static boolean startsWithSmallKanaOrChouon(final String word) {
        return SMALL_KANA_AND_CHOUON_CODE_POINTS.contains(word.codePointAt(0));
    }

    private static boolean isSokuonChouonOnly(final String word) {
        return word.codePoints().allMatch(SOKUON_CHOUON_CODE_POINTS::contains);
    }

    // Full-width letters and digits are already converted to ASCII by the char filter, so only ASCII is checked.
    private static boolean isAsciiLetterOrDigit(final int codePoint) {
        return codePoint < 0x80 && Character.isLetterOrDigit(codePoint);
    }

    /**
     * Adds the excluded fragments of a field to the counters. They are logged as a summary for each field, without the words,
     * because logging every fragment would flood the log and the text of the documents must not be logged.
     */
    private void recordExcludedFragments(final String field, final String lang, final Map<FragmentExclusion, Integer> excludedFragments) {
        if (excludedFragments.isEmpty()) {
            return;
        }
        excludedFragments.forEach((reason, count) -> excludedFragmentCounts.get(reason).addAndGet(count));
        if (logger.isDebugEnabled()) {
            logger.debug("Excluded fragments: field={}, lang={}, counts={}", field, lang, excludedFragments);
        }
    }

    /**
     * Creates an item of a word of a document: a fragment (a token) or a compound word.
     * @param word The word
     * @param reading The reading of the word given by the analyzer, or null to convert the reading from the word
     * @param field The field of the document
     * @param lang The language of the document, or null
     * @param tags The tags
     * @param roles The roles
     * @param readingConverter The converter used when the reading is null
     * @param contentsReadingConverter The converter used for the reading given by the analyzer
     * @return The item
     * @throws IOException If the reading conversion fails
     */
    private SuggestItem createDocumentItem(final String word, final String reading, final String field, final String lang,
            final String[] tags, final String[] roles, final ReadingConverter readingConverter,
            final ReadingConverter contentsReadingConverter) throws IOException {
        final List<String> readingList =
                reading == null ? readingConverter.convert(word, field, lang) : contentsReadingConverter.convert(reading, field, lang);
        readingList.add(word);
        final String[] words = { word };
        final String[][] readings = { readingList.toArray(String[]::new) };
        final String[] langs = lang == null ? new String[] {} : new String[] { lang };
        return new SuggestItem(words, readings, new String[] { field }, 1L, 0, -1, tags, roles, langs, SuggestItem.Kind.DOCUMENT);
    }

    /**
     * The result of the tokenizer stage for a chunk. It is one of: the result (it may have no token, when the tokenizer provides no
     * part of speech), null result (not available), or an exception.
     */
    private static final class TokenizerStageFetch {

        /** The chunk text given to the analyzer (trimmed, not blank). */
        final String chunkText;

        /** The result, or null if it is not available or failed. */
        final TokenizerStageResult result;

        /** The exception thrown by the analyzer, or null. */
        final RuntimeException failure;

        TokenizerStageFetch(final String chunkText, final TokenizerStageResult result, final RuntimeException failure) {
            this.chunkText = chunkText;
            this.result = result;
            this.failure = failure;
        }
    }

    /**
     * The inflected adjectives and the compound words of a field, both found from the tokenizer stage.
     */
    private static final class TokenizerStageOutcome {

        /** Used when the tokenizer stage is not requested: nothing is excluded and there is no compound word. */
        static final TokenizerStageOutcome NONE = new TokenizerStageOutcome(InflectedAdjectives.NONE, List.of());

        final InflectedAdjectives inflectedAdjectives;

        /** The items of the compound words of every chunk. Empty when the compound words are disabled. */
        final List<SuggestItem> compoundItems;

        TokenizerStageOutcome(final InflectedAdjectives inflectedAdjectives, final List<SuggestItem> compoundItems) {
            this.inflectedAdjectives = inflectedAdjectives;
            this.compoundItems = compoundItems;
        }
    }

    /**
     * Gets the tokenizer stage once for each chunk of the text, and finds the inflected adjectives and creates the compound words
     * from it. The chunks are the same as those of the tokens ({@link #analyzeTextByChunk}). Each chunk is processed and the result
     * is released before the next chunk is requested, because the tokenizer stage has the attributes of every token and keeping
     * it for all the chunks of a long field would increase the peak heap. What is kept for a chunk is only the inflected forms
     * ((start, end) and term) and the items of the compound words.
     * An exception of the analyzer is not thrown, because the analysis of the tokenizer stage is additional and must not break
     * the indexing of the fragments.
     * @return The outcome. {@link TokenizerStageOutcome#NONE} if neither the inflected forms nor the compound words are enabled
     */
    private TokenizerStageOutcome analyzeTokenizerStages(final SuggestAnalyzer analyzer, final String field, final String text,
            final String lang, final String[] tags, final String[] roles, final ReadingConverter readingConverter,
            final ReadingConverter contentsReadingConverter) {
        if (!compoundEnabled && !inflectionEnabled) {
            return TokenizerStageOutcome.NONE;
        }
        // The element of a chunk is added for every chunk (an empty map for a blank chunk) so that the index is the chunk index.
        final List<Map<TokenSpan, String>> inflectedTermsByChunk = new ArrayList<>();
        final Map<InflectionUndetermined, Integer> undeterminedChunks = new EnumMap<>(InflectionUndetermined.class);
        final List<SuggestItem> compoundItems = new ArrayList<>();
        final Map<CompoundDegradation, Integer> degradedChunks = new EnumMap<>(CompoundDegradation.class);

        forEachChunk(text, (chunk, ignoredIsLast) -> {
            final TokenizerStageFetch stageFetch = fetchTokenizerStage(analyzer, field, lang, chunk);
            if (inflectionEnabled) {
                inflectedTermsByChunk.add(findInflectedTerms(stageFetch, field, lang, undeterminedChunks));
            }
            if (compoundEnabled && stageFetch != null) {
                final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);
                compoundItems.addAll(createCompoundItemsOfChunk(stageFetch, field, lang, tags, roles, readingConverter,
                        contentsReadingConverter, degradations));
                for (final CompoundDegradation cause : degradations) {
                    degradedChunks.merge(cause, 1, Integer::sum);
                }
            }
        });

        recordInflectionUndetermined(field, lang, undeterminedChunks);
        if (compoundEnabled) {
            warnIfDegraded(field, lang, degradedChunks);
        }
        return new TokenizerStageOutcome(new InflectedAdjectives(inflectedTermsByChunk), compoundItems);
    }

    /**
     * Gets the tokenizer stage of a chunk. An exception of the analyzer is kept in the result.
     * @param chunk The chunk, not trimmed
     * @return The result, or null for a blank chunk (the analyzer is not called)
     */
    private TokenizerStageFetch fetchTokenizerStage(final SuggestAnalyzer analyzer, final String field, final String lang,
            final String chunk) {
        final String chunkText = chunk.trim();
        if (chunkText.isEmpty()) {
            return null;
        }
        try {
            return new TokenizerStageFetch(chunkText, analyzer.analyzeTokenizerStage(chunkText, field, lang), null);
        } catch (final RuntimeException e) {
            return new TokenizerStageFetch(chunkText, null, e);
        }
    }

    /**
     * The inflected forms of the adjectives found by the tokenizer stage, for each chunk. A token of the final stage is matched by the
     * offsets in the chunk, because the offsets of both stages are positions in the (trimmed) chunk and start from 0 for each chunk.
     */
    private static final class InflectedAdjectives {

        static final InflectedAdjectives NONE = new InflectedAdjectives(List.of());

        /** For each chunk: (start, end) of the tokenizer stage token mapped to its term. */
        private final List<Map<TokenSpan, String>> termsByChunk;

        InflectedAdjectives(final List<Map<TokenSpan, String>> termsByChunk) {
            this.termsByChunk = termsByChunk;
        }

        /**
         * Returns true if the token is an inflected adjective in the chunk. The term of the tokenizer stage is lower-cased before the
         * comparison, because the final stage has a lowercase filter. A token whose term does not match is not excluded,
         * because it may not be the same token (the offsets are the same, but the term was changed).
         */
        boolean contains(final int chunkIndex, final AnalyzeToken token) {
            if (chunkIndex >= termsByChunk.size()) {
                return false;
            }
            final String stageTerm = termsByChunk.get(chunkIndex).get(new TokenSpan(token.getStartOffset(), token.getEndOffset()));
            return stageTerm != null && stageTerm.toLowerCase(Locale.ROOT).equals(token.getTerm());
        }
    }

    private record TokenSpan(int startOffset, int endOffset) {
    }

    /**
     * Finds the inflected adjectives of a chunk from its tokenizer stage, and counts the chunk in {@code undeterminedChunks} if it
     * could not be judged.
     * @param stageFetch The tokenizer stage of the chunk, or null for a blank chunk
     * @return The terms of the inflected adjectives by (start, end). Empty if there is none or the chunk could not be judged
     */
    private Map<TokenSpan, String> findInflectedTerms(final TokenizerStageFetch stageFetch, final String field, final String lang,
            final Map<InflectionUndetermined, Integer> undeterminedChunks) {
        final Map<TokenSpan, String> terms = new HashMap<>();
        if (stageFetch == null) {
            return terms;
        }
        final InflectionUndetermined cause = findUndeterminedCause(stageFetch);
        if (cause != null) {
            undeterminedChunks.merge(cause, 1, Integer::sum);
            if (stageFetch.failure != null && logger.isDebugEnabled()) {
                logger.debug("Failed to get the tokenizer stage for the inflection forms: field={}, lang={}, textSize={}", field, lang,
                        stageFetch.chunkText.length(), stageFetch.failure);
            }
            return terms;
        }
        for (final AnalyzeToken stageToken : stageFetch.result.getTokens()) {
            if (isInflectedAdjective(stageToken)) {
                terms.put(new TokenSpan(stageToken.getStartOffset(), stageToken.getEndOffset()), stageToken.getTerm());
            }
        }
        return terms;
    }

    private void recordInflectionUndetermined(final String field, final String lang,
            final Map<InflectionUndetermined, Integer> undeterminedChunks) {
        if (undeterminedChunks.isEmpty()) {
            return;
        }
        undeterminedChunks.forEach((cause, count) -> inflectionUndeterminedChunkCounts.get(cause).addAndGet(count));
        // Only logged at debug level: this is normal for a non-Japanese analyzer, and the reason is logged by the analyzer.
        if (logger.isDebugEnabled()) {
            logger.debug("Inflection forms were not judged for some chunks: field={}, lang={}, chunks={}", field, lang, undeterminedChunks);
        }
    }

    private static InflectionUndetermined findUndeterminedCause(final TokenizerStageFetch fetch) {
        if (fetch.failure != null) {
            return InflectionUndetermined.FAILURE;
        }
        if (fetch.result == null) {
            return InflectionUndetermined.STAGE_UNAVAILABLE;
        }
        return fetch.result.getTokens().isEmpty() ? InflectionUndetermined.NO_PART_OF_SPEECH : null;
    }

    /**
     * Returns true if the token is a {@code 形容詞-自立} that is not the basic form. A token without the inflection form is not
     * judged as inflected, so that nothing is excluded when the tokenizer does not give the attribute.
     */
    private static boolean isInflectedAdjective(final AnalyzeToken stageToken) {
        final Map<String, Object> attributes = stageToken.getAttributes();
        if (attributes == null) {
            return false;
        }
        final Object partOfSpeech = attributes.get(PART_OF_SPEECH_ATTRIBUTE);
        final Object inflectionForm = attributes.get(INFLECTION_FORM_ATTRIBUTE);
        return INDEPENDENT_ADJECTIVE.equals(partOfSpeech) && inflectionForm instanceof String && !((String) inflectionForm).isEmpty()
                && !BASIC_FORM.equals(inflectionForm);
    }

    private List<SuggestItem> createCompoundItemsOfChunk(final TokenizerStageFetch stageFetch, final String field, final String lang,
            final String[] tags, final String[] roles, final ReadingConverter readingConverter,
            final ReadingConverter contentsReadingConverter, final Set<CompoundDegradation> degradations) {
        compoundAnalyzedChunkCount.incrementAndGet();
        final String chunkText = stageFetch.chunkText;
        final TokenizerStageResult stageResult = stageFetch.result;
        final List<SuggestItem> chunkItems = new ArrayList<>();
        if (stageFetch.failure != null) {
            degradations.add(CompoundDegradation.FAILURE);
            logCompoundFailure(field, lang, chunkText.length(), stageFetch.failure);
        } else if (stageResult == null) {
            degradations.add(CompoundDegradation.STAGE_UNAVAILABLE);
        } else if (stageResult.getTokens().isEmpty()) {
            degradations.add(CompoundDegradation.NO_PART_OF_SPEECH);
        } else {
            final List<AnalyzeToken> tokens = stageResult.getTokens();
            final String charFilteredText = stageResult.getCharFilteredText();
            // The nouns and the words with numbers fail independently, so that a failure of one keeps the words of the other.
            final List<Supplier<List<CompoundWord>>> extractions =
                    List.of(() -> extractCompoundWords(tokens, charFilteredText, degradations),
                            () -> extractNumericCompoundWords(tokens, charFilteredText, degradations));
            for (final Supplier<List<CompoundWord>> extraction : extractions) {
                try {
                    final List<SuggestItem> extractedItems = new ArrayList<>();
                    for (final CompoundWord compoundWord : extraction.get()) {
                        // The whole word is dropped: its head is broken, so the boundary of the rest is not reliable either.
                        final FragmentExclusion exclusion =
                                fragmentFilterEnabled ? findFragmentExclusion(compoundWord.surface, lang) : null;
                        if (exclusion == FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD) {
                            excludedFragmentCounts.get(exclusion).incrementAndGet();
                            continue;
                        }
                        extractedItems.add(createDocumentItem(compoundWord.surface, compoundWord.reading, field, lang, tags, roles,
                                readingConverter, contentsReadingConverter));
                    }
                    chunkItems.addAll(extractedItems);
                } catch (final IOException | RuntimeException e) {
                    // Compound words are additional candidates: a failure must not break the indexing of the fragments.
                    degradations.add(CompoundDegradation.FAILURE);
                    logCompoundFailure(field, lang, chunkText.length(), e);
                }
            }
        }

        if (!chunkItems.isEmpty()) {
            compoundChunkCount.incrementAndGet();
            compoundWordCount.addAndGet(chunkItems.size());
        }
        for (final CompoundDegradation cause : degradations) {
            degradedChunkCounts.get(cause).incrementAndGet();
        }
        if (degradations.contains(CompoundDegradation.NO_PART_OF_SPEECH)) {
            logNoPartOfSpeech(field, lang);
        }
        // The chunks that only lack the part of speech are logged by logNoPartOfSpeech, and the analyzer logs the reason.
        if (!degradations.isEmpty() && !degradations.equals(EnumSet.of(CompoundDegradation.NO_PART_OF_SPEECH)) && logger.isDebugEnabled()) {
            logger.debug("Compound words degraded: field={}, lang={}, textSize={}, causes={}", field, lang, chunkText.length(),
                    degradations);
        }
        return chunkItems;
    }

    /**
     * Summarizes the chunks without part of speech at most once per minute. Without it, a Japanese environment where the part of
     * speech is no longer obtained (e.g. a changed attribute key, or a tokenizer that returns no attribute) would generate
     * no compound word without any notice. The text is not logged.
     */
    private void logNoPartOfSpeech(final String field, final String lang) {
        final String message = "Chunks without part of speech were not analyzed for compound words: field={}, lang={}, "
                + "noPartOfSpeechChunks={}, analyzedChunks={}, compoundWords={}. This is normal for a non-Japanese analyzer, "
                + "but if this log keeps appearing in a Japanese (Kuromoji) environment, the partOfSpeech attribute may not be obtained";
        final long noPartOfSpeechChunks = degradedChunkCounts.get(CompoundDegradation.NO_PART_OF_SPEECH).get();
        if (noPartOfSpeechInfoLimiter.tryAcquire()) {
            logger.info(message, field, lang, noPartOfSpeechChunks, compoundAnalyzedChunkCount.get(), compoundWordCount.get());
        } else if (logger.isDebugEnabled()) {
            logger.debug(message, field, lang, noPartOfSpeechChunks, compoundAnalyzedChunkCount.get(), compoundWordCount.get());
        }
    }

    /**
     * Logs a warning for the causes that are not expected in normal operation. Warnings are aggregated for each field of a document,
     * and limited by time, because a text without white spaces can make every chunk fall back.
     * {@link CompoundDegradation#NO_PART_OF_SPEECH} and {@link CompoundDegradation#OVER_LIMIT} are expected and not warned.
     * {@link CompoundDegradation#FAILURE} is logged separately when it happens (see {@link #createCompoundItemsOfChunk}).
     */
    private void warnIfDegraded(final String field, final String lang, final Map<CompoundDegradation, Integer> degradedChunks) {
        final boolean unexpected = degradedChunks.containsKey(CompoundDegradation.STAGE_UNAVAILABLE)
                || degradedChunks.containsKey(CompoundDegradation.INVALID_OFFSET)
                || degradedChunks.containsKey(CompoundDegradation.TEXT_MISMATCH);
        if (!unexpected) {
            return;
        }
        final Map<CompoundDegradation, Long> totals = new EnumMap<>(CompoundDegradation.class);
        degradedChunkCounts.forEach((cause, count) -> totals.put(cause, count.get()));
        logCompoundWarning(degradationWarnLimiter,
                "Compound words were not generated for some chunks (fragments only): field={}, lang={}, degradedChunks={}, "
                        + "totalDegradedChunks={}, totalAnalyzedChunks={}, totalCompoundWords={}",
                field, lang, degradedChunks, totals, compoundAnalyzedChunkCount.get(), compoundWordCount.get());
    }

    // The text is not logged. The stack trace is only at debug level, so that a frequent failure does not flood the warnings.
    private void logCompoundFailure(final String field, final String lang, final int textSize, final Exception e) {
        final String message = "Failed to create compound words: field={}, lang={}, textSize={}, error={}";
        if (failureWarnLimiter.tryAcquire()) {
            logger.warn(message, field, lang, textSize, e.toString());
            if (logger.isDebugEnabled()) {
                logger.debug("Stack trace of the failure to create compound words: field={}, lang={}, textSize={}", field, lang, textSize,
                        e);
            }
        } else if (logger.isDebugEnabled()) {
            logger.debug(message, field, lang, textSize, e.toString(), e);
        }
    }

    private void logCompoundWarning(final LogRateLimiter limiter, final String message, final Object... params) {
        if (limiter.tryAcquire()) {
            logger.warn(message, params);
        } else {
            logger.debug(message, params);
        }
    }

    /**
     * Extracts the compound words from the tokens of the tokenizer stage: the maximal runs of adjacent tokens
     * whose part of speech is a target, with 2 to {@code compoundMaxTokens} tokens and a surface up to
     * {@code compoundMaxLength} characters (all counted after the symbol tokens at both ends are removed).
     *
     * <p>A token whose surface has a break character ({@code fess.suggest.compound.break.chars}, the brackets by default), or whose
     * surface is exactly equal to a break token ({@code fess.suggest.compound.break.tokens}, {@code ら} by default), is a
     * break token. Like a token that is not a target, it is not put in any run and it ends the run before it, so the runs before
     * and after it are evaluated independently. The token is never cut: a token such as {@code (@} or {@code .)} is a break token
     * as a whole, while {@code いくら} is not a break token because only an exact match counts. Cutting a run is the normal behavior,
     * so it is not counted as a degradation.</p>
     *
     * <p>The symbol tokens at both ends of a run are removed before the run is checked, because the tokenizer gives some ASCII
     * symbols (such as {@code .}, {@code -} and {@code )}) a target part of speech, and they make noises like {@code place-} or
     * {@code (@name)}. The symbol tokens inside a run are kept (such as {@code togetter.com}). A symbol token has no letter
     * or digit in its surface.</p>
     *
     * <p>The offsets of the tokens are positions in the original text, while {@code charFilteredText} has been changed by
     * the char filters and can have a different length. So the offsets are used only for the adjacency of the tokens,
     * and never applied to {@code charFilteredText}. The existence of a compound word is checked by {@code contains},
     * which is a necessary condition only (the same string may exist at another position).</p>
     *
     * @param tokens The tokens of the tokenizer stage
     * @param charFilteredText The text after the char filters
     * @param degradations The causes why a run of tokens is not used are added to this set
     * @return The compound words
     */
    List<CompoundWord> extractCompoundWords(final List<AnalyzeToken> tokens, final String charFilteredText,
            final Set<CompoundDegradation> degradations) {
        return joinRuns(tokens, charFilteredText, index -> isCompoundTarget(tokens.get(index)), index -> false, run -> true, degradations);
    }

    /**
     * Extracts the words with numbers (for example {@code iphone17}, {@code 2026年度予算}). They are the same maximal runs as
     * {@link #extractCompoundWords}, except that a run also has the numbers of ASCII digits and {@code 年} / {@code 年度} / {@code 年代} just after
     * them. Only a run that has such a number is used, so the same words are not generated twice from the same position.
     * See {@link #planNumericRuns} for the numbers that are excluded.
     *
     * @param tokens The tokens of the tokenizer stage
     * @param charFilteredText The text after the char filters
     * @param degradations The causes why a run of tokens is not used are added to this set
     * @return The words with numbers
     */
    private List<CompoundWord> extractNumericCompoundWords(final List<AnalyzeToken> tokens, final String charFilteredText,
            final Set<CompoundDegradation> degradations) {
        final NumericRunPlan plan = planNumericRuns(tokens);
        final IntPredicate joinable = index -> {
            final AnalyzeToken token = tokens.get(index);
            if (plan.excluded.get(index) || hasAnyCharOf(token, RANGE_SYMBOLS)) {
                return false;
            }
            return isCompoundTarget(token) || isAsciiNumber(token) || isYearOfNumber(tokens, index, plan);
        };
        return joinRuns(tokens, charFilteredText, joinable, plan.runStarts::get, this::isWordWithNumber, degradations);
    }

    /**
     * Joins the maximal runs of adjacent joinable tokens. A break token and a token with invalid offsets end a run.
     *
     * @param tokens The tokens of the tokenizer stage
     * @param charFilteredText The text after the char filters
     * @param joinable Whether the token at the index can be in a run
     * @param startsRun Whether the token at the index must not be joined with the token before it
     * @param wanted Whether a run (without the symbol tokens at both ends) is used
     * @param degradations The causes why a run of tokens is not used are added to this set
     * @return The words
     */
    private List<CompoundWord> joinRuns(final List<AnalyzeToken> tokens, final String charFilteredText, final IntPredicate joinable,
            final IntPredicate startsRun, final Predicate<List<AnalyzeToken>> wanted, final Set<CompoundDegradation> degradations) {
        final List<CompoundWord> compoundWords = new ArrayList<>();
        final List<AnalyzeToken> run = new ArrayList<>();
        AnalyzeToken prev = null;
        for (int i = 0; i < tokens.size(); i++) {
            final AnalyzeToken token = tokens.get(i);
            final boolean validOffsets = hasValidOffsets(token, prev);
            prev = token;
            if (!validOffsets) {
                degradations.add(CompoundDegradation.INVALID_OFFSET);
                flushRun(run, charFilteredText, wanted, compoundWords, degradations);
                continue;
            }
            if (!joinable.test(i) || isBreakToken(token)) {
                flushRun(run, charFilteredText, wanted, compoundWords, degradations);
                continue;
            }
            final boolean continuesRun = run.isEmpty() || !startsRun.test(i) && isAdjacent(run.get(run.size() - 1), token);
            if (!continuesRun) {
                flushRun(run, charFilteredText, wanted, compoundWords, degradations);
            }
            run.add(token);
        }
        flushRun(run, charFilteredText, wanted, compoundWords, degradations);
        return compoundWords;
    }

    /** Where the runs of the words with numbers are cut, by the indexes of the tokens. */
    private static final class NumericRunPlan {

        /** The tokens that are not put in any run: the excluded numbers, with their currency or counter. */
        final BitSet excluded = new BitSet();

        /** The tokens that are not joined with the token before them. */
        final BitSet runStarts = new BitSet();
    }

    /** Finds the groups of numbers, and decides for each whether it is joined, excluded or cuts a run. */
    private NumericRunPlan planNumericRuns(final List<AnalyzeToken> tokens) {
        final NumericRunPlan plan = new NumericRunPlan();
        int index = 0;
        while (index < tokens.size()) {
            if (isNumber(tokens.get(index))) {
                final int lastIndex = findNumberGroupEnd(tokens, index);
                planNumberGroup(tokens, index, lastIndex, plan);
                index = lastIndex + 1;
            } else {
                index++;
            }
        }
        return plan;
    }

    /**
     * Finds the last number of the group of numbers that starts at {@code firstIndex}. A group is adjacent numbers, with the adjacent
     * tokens without letter or digit, or the long vowel marks, between them (such as {@code 1,234} and {@code 03-1234}). White spaces,
     * {@code 、}, {@code 。}, the currencies written before an amount and the tokens that break compound words do not connect numbers
     * ({@code 7} and {@code 100} of {@code G7€100}, {@code 17} and {@code 3000} of {@code iPhone17(3000円)}).
     */
    private int findNumberGroupEnd(final List<AnalyzeToken> tokens, final int firstIndex) {
        int lastIndex = firstIndex;
        for (int i = firstIndex + 1; i < tokens.size() && isAdjacent(tokens.get(i - 1), tokens.get(i)); i++) {
            if (isNumber(tokens.get(i))) {
                lastIndex = i;
            } else if (!isSymbolBetweenNumbers(tokens.get(i)) || isNumberSeparator(tokens.get(i)) || isBreakToken(tokens.get(i))) {
                break;
            }
        }
        return lastIndex;
    }

    /**
     * Decides how a group of numbers is used. The rules are applied in this order, and the first that matches decides.
     */
    private void planNumberGroup(final List<AnalyzeToken> tokens, final int firstIndex, final int lastIndex, final NumericRunPlan plan) {
        final AnalyzeToken previous =
                firstIndex > 0 && isAdjacent(tokens.get(firstIndex - 1), tokens.get(firstIndex)) ? tokens.get(firstIndex - 1) : null;
        final int nextIndex = lastIndex + 1;
        final AnalyzeToken next =
                nextIndex < tokens.size() && isAdjacent(tokens.get(lastIndex), tokens.get(nextIndex)) ? tokens.get(nextIndex) : null;

        // A date is used up to the year.
        if (previous != null && YEAR_SUFFIXES.contains(previous.getTerm())) {
            plan.runStarts.set(firstIndex);
        }
        // A part of these would have another meaning (会員3万 to 会員3, 3000〜5000円 to 3000).
        if (isPartlyKanjiOrDateOrRange(tokens.subList(firstIndex, nextIndex))) {
            plan.excluded.set(firstIndex, nextIndex);
            return;
        }
        final int currencyBefore = findCurrencyBefore(tokens, firstIndex);
        if (currencyBefore >= 0) {
            plan.excluded.set(currencyBefore, nextIndex);
            return;
        }
        final boolean modelNumber = previous != null && isAsciiLetters(previous.getTerm());
        final int currencyAfter = findCurrencyAfter(tokens, lastIndex, modelNumber);
        if (currencyAfter >= 0) {
            plan.excluded.set(firstIndex, currencyAfter + 1);
            return;
        }
        if (next == null || YEAR_SUFFIXES.contains(next.getTerm())) {
            return;
        }
        // Checked before the model number, so that a date is not kept as one (NHK27日).
        final boolean dateUnitFollows = next.getTerm().startsWith(MONTH) || DAY.equals(next.getTerm());
        final String nextPartOfSpeech = partOfSpeechOf(next);
        final boolean suffixFollows = nextPartOfSpeech.startsWith(SUFFIX_PREFIX);
        final boolean countingSuffixFollows = COUNTER.equals(nextPartOfSpeech) && !VERSION.equals(next.getTerm());
        // A model number is kept without the suffix (iPhone17用 to iphone17).
        if (!dateUnitFollows && suffixFollows && !countingSuffixFollows && modelNumber) {
            plan.runStarts.set(nextIndex);
            return;
        }
        if (dateUnitFollows || suffixFollows) {
            plan.excluded.set(firstIndex, nextIndex + 1);
        }
    }

    /**
     * Finds the currency after an amount. The currency after a model number is not taken as its own if it is followed by a number
     * (￥ of {@code iPhone17￥159800}) or written after a white space ({@code iPhone17 円}). After other numbers it is always taken,
     * so that an amount followed by another number ({@code 100€ 200€}) is not made a word.
     * @return The index of the last token of the currency, or -1 if there is none
     */
    private int findCurrencyAfter(final List<AnalyzeToken> tokens, final int lastIndex, final boolean modelNumber) {
        final int nextIndex = findNeighborIndex(tokens, lastIndex, 1);
        if (nextIndex < 0) {
            return -1;
        }
        final int qualifiedDollarIndex = findQualifiedDollarIndex(tokens, nextIndex);
        final int currencyIndex = qualifiedDollarIndex >= 0 ? qualifiedDollarIndex
                : CURRENCIES_AFTER_NUMBER.contains(upperCaseTermOf(tokens.get(nextIndex))) ? nextIndex : -1;
        if (currencyIndex < 0) {
            return -1;
        }
        final boolean spaced = isOneWhiteSpace(tokens.get(lastIndex + 1));
        final boolean beforeNextNumber =
                CURRENCIES_BEFORE_NUMBER.contains(upperCaseTermOf(tokens.get(currencyIndex))) && isFollowedByNumber(tokens, currencyIndex);
        return modelNumber && (spaced || beforeNextNumber) ? -1 : currencyIndex;
    }

    /**
     * Finds the dollar after the words that tell which dollar it is, such as {@code 台湾ドル} and {@code US$}.
     * @param index The index of the first of these words
     * @return The index of the dollar, or -1 if there is none
     */
    private int findQualifiedDollarIndex(final List<AnalyzeToken> tokens, final int index) {
        for (int i = index; isDollarQualifier(tokens.get(i)) && areNeighbors(tokens, i, i + 1); i++) {
            if (DOLLARS_AFTER_QUALIFIER.contains(tokens.get(i + 1).getTerm())) {
                return i + 1;
            }
        }
        return -1;
    }

    private boolean isDollarQualifier(final AnalyzeToken token) {
        return COUNTRY.equals(partOfSpeechOf(token)) || DOLLAR_QUALIFIERS.contains(upperCaseTermOf(token));
    }

    /**
     * Finds the currency before the number at {@code index}, also over one white space (such as {@code ¥ 3,000}).
     * @return The index of the currency, or -1 if there is none
     */
    private int findCurrencyBefore(final List<AnalyzeToken> tokens, final int index) {
        final int candidate = findNeighborIndex(tokens, index, -1);
        return candidate >= 0 && CURRENCIES_BEFORE_NUMBER.contains(upperCaseTermOf(tokens.get(candidate))) ? candidate : -1;
    }

    /** True if a number is next to the token at {@code index}, also over one white space. */
    private boolean isFollowedByNumber(final List<AnalyzeToken> tokens, final int index) {
        final int nextIndex = findNeighborIndex(tokens, index, 1);
        return nextIndex >= 0 && isNumber(tokens.get(nextIndex));
    }

    /**
     * The index of the token next to the one at {@code index}, skipping one white space.
     * @param step -1 to look before the token, 1 to look after it
     * @return The index, or -1 if there is no adjacent token
     */
    private int findNeighborIndex(final List<AnalyzeToken> tokens, final int index, final int step) {
        int candidate = index + step;
        if (areNeighbors(tokens, index, candidate) && isOneWhiteSpace(tokens.get(candidate))) {
            candidate += step;
        }
        return areNeighbors(tokens, candidate - step, candidate) ? candidate : -1;
    }

    private static String upperCaseTermOf(final AnalyzeToken token) {
        return token.getTerm().toUpperCase(Locale.ROOT);
    }

    /** True if both indexes, which differ by 1, are in the list and their tokens are adjacent. */
    private boolean areNeighbors(final List<AnalyzeToken> tokens, final int index, final int otherIndex) {
        final int first = Math.min(index, otherIndex);
        return first >= 0 && first + 1 < tokens.size() && isAdjacent(tokens.get(first), tokens.get(first + 1));
    }

    private static boolean isOneWhiteSpace(final AnalyzeToken token) {
        return token.getTerm().length() == 1 && token.getTerm().isBlank();
    }

    private static boolean isNumberSeparator(final AnalyzeToken token) {
        return token.getTerm().isBlank() || NUMBER_SEPARATING_PUNCTUATIONS.contains(token.getTerm())
                || CURRENCIES_BEFORE_NUMBER.contains(token.getTerm());
    }

    private boolean isSymbolBetweenNumbers(final AnalyzeToken token) {
        return isSymbolToken(token) || token.getTerm().chars().allMatch(c -> LONG_VOWEL_MARKS.indexOf(c) >= 0);
    }

    private static boolean hasAnyCharOf(final AnalyzeToken token, final String chars) {
        return token.getTerm().chars().anyMatch(c -> chars.indexOf(c) >= 0);
    }

    /** True if the group has both kanji numerals and ASCII digits, or a symbol of a date or a range. */
    private boolean isPartlyKanjiOrDateOrRange(final List<AnalyzeToken> numberGroup) {
        final boolean hasAsciiNumber = numberGroup.stream().anyMatch(this::isAsciiNumber);
        final boolean hasKanjiNumber = numberGroup.stream().anyMatch(token -> isNumber(token) && !isAsciiNumber(token));
        return hasAsciiNumber && hasKanjiNumber || numberGroup.stream().anyMatch(token -> hasAnyCharOf(token, DATE_AND_RANGE_SYMBOLS));
    }

    private boolean isYearOfNumber(final List<AnalyzeToken> tokens, final int index, final NumericRunPlan plan) {
        return index > 0 && YEAR_SUFFIXES.contains(tokens.get(index).getTerm()) && isAsciiNumber(tokens.get(index - 1))
                && !plan.excluded.get(index - 1) && isAdjacent(tokens.get(index - 1), tokens.get(index));
    }

    /** True if the run has a number of ASCII digits and a token other than numbers, symbols and long vowel marks. */
    private boolean isWordWithNumber(final List<AnalyzeToken> run) {
        return run.stream().anyMatch(this::isAsciiNumber)
                && run.stream().anyMatch(token -> !isNumber(token) && !isSymbolBetweenNumbers(token));
    }

    private boolean hasValidOffsets(final AnalyzeToken token, final AnalyzeToken prev) {
        final boolean validRange = 0 <= token.getStartOffset() && token.getStartOffset() < token.getEndOffset();
        return validRange && (prev == null || prev.getEndOffset() <= token.getStartOffset());
    }

    private boolean isAdjacent(final AnalyzeToken token, final AnalyzeToken nextToken) {
        return token.getEndOffset() == nextToken.getStartOffset();
    }

    /** The part of speech of the token, or an empty string if the tokenizer gives none. */
    private String partOfSpeechOf(final AnalyzeToken token) {
        final Map<String, Object> attributes = token.getAttributes();
        final Object partOfSpeech = attributes == null ? null : attributes.get(PART_OF_SPEECH_ATTRIBUTE);
        return partOfSpeech instanceof String ? (String) partOfSpeech : StringUtil.EMPTY;
    }

    private boolean isCompoundTarget(final AnalyzeToken token) {
        return COMPOUND_PARTS_OF_SPEECH.contains(partOfSpeechOf(token));
    }

    private boolean isNumber(final AnalyzeToken token) {
        return NUMBER.equals(partOfSpeechOf(token));
    }

    // Full-width digits are already converted to ASCII by the char filter. Kanji numerals are not included.
    private boolean isAsciiNumber(final AnalyzeToken token) {
        return isNumber(token) && token.getTerm().chars().allMatch(c -> c >= '0' && c <= '9');
    }

    private static boolean isAsciiLetters(final String term) {
        return term.chars().allMatch(c -> c < 0x80 && Character.isLetter(c));
    }

    private boolean isBreakToken(final AnalyzeToken token) {
        final String term = token.getTerm();
        return compoundBreakTokens.contains(term) || term.codePoints().anyMatch(compoundBreakCodePoints::contains);
    }

    /**
     * Makes a compound word from the run if the run is valid and wanted, and clears the run.
     */
    private void flushRun(final List<AnalyzeToken> run, final String charFilteredText, final Predicate<List<AnalyzeToken>> wanted,
            final List<CompoundWord> compoundWords, final Set<CompoundDegradation> degradations) {
        try {
            // Trimmed before every check, so that the limits and the text check are applied to the words that are really generated.
            final List<AnalyzeToken> trimmedRun = trimSymbolTokens(run);
            // Before the limits, so that a run that is not wanted is not counted as a degradation.
            if (trimmedRun.size() < 2 || !wanted.test(trimmedRun)) {
                return;
            }
            if (trimmedRun.size() > compoundMaxTokens) {
                degradations.add(CompoundDegradation.OVER_LIMIT);
                return;
            }
            final String rawSurface = trimmedRun.stream().map(AnalyzeToken::getTerm).collect(Collectors.joining());
            if (!charFilteredText.contains(rawSurface)) {
                degradations.add(CompoundDegradation.TEXT_MISMATCH);
                return;
            }
            final String surface = rawSurface.toLowerCase(Locale.ROOT);
            if (surface.length() > compoundMaxLength) {
                degradations.add(CompoundDegradation.OVER_LIMIT);
                return;
            }
            compoundWords.add(new CompoundWord(surface, joinReadings(trimmedRun)));
        } finally {
            run.clear();
        }
    }

    /**
     * Removes the symbol tokens, and the tokens that consist only of the small tsu and the long vowel marks (when the fragment filter
     * is enabled), from both ends of the run. The tokens inside the run are kept (such as {@code ぴー先生}).
     * @return A view of the run without these tokens at both ends. It is invalid after the run is changed.
     */
    private List<AnalyzeToken> trimSymbolTokens(final List<AnalyzeToken> run) {
        int fromIndex = 0;
        int toIndex = run.size();
        while (fromIndex < toIndex && isTrimmedAtEnd(run.get(fromIndex))) {
            fromIndex++;
        }
        while (fromIndex < toIndex && isTrimmedAtEnd(run.get(toIndex - 1))) {
            toIndex--;
        }
        return run.subList(fromIndex, toIndex);
    }

    private boolean isTrimmedAtEnd(final AnalyzeToken token) {
        return isSymbolToken(token) || (fragmentFilterEnabled && isSokuonChouonOnly(token.getTerm()));
    }

    // Checked by code points, so that a surrogate pair of a letter is a letter. The long vowel mark (U+30FC) is a letter.
    private boolean isSymbolToken(final AnalyzeToken token) {
        return token.getTerm().codePoints().noneMatch(Character::isLetterOrDigit);
    }

    /**
     * Joins the readings of the tokens as katakana. A token without reading is replaced by its lower-cased surface.
     * When no token has a reading (for example {@code sgxcfg.ini}), the result is the lower-cased surface, not null: the reading of
     * the compound word is not converted from the surface by the reading converter, which sends analysis requests for every
     * occurrence of the word, because the tokenizer has already found no reading for it.
     * @return The joined reading
     */
    private String joinReadings(final List<AnalyzeToken> run) {
        final StringBuilder reading = new StringBuilder();
        for (final AnalyzeToken token : run) {
            final Object tokenReading = token.getAttributes() == null ? null : token.getAttributes().get(READING_ATTRIBUTE);
            if (tokenReading instanceof String && !((String) tokenReading).isEmpty()) {
                reading.append((String) tokenReading);
            } else {
                reading.append(token.getTerm().toLowerCase(Locale.ROOT));
            }
        }
        return reading.toString();
    }

    /**
     * A compound word.
     */
    static final class CompoundWord {

        /** The lower-cased surface. */
        final String surface;

        /** The joined readings of the tokens. */
        final String reading;

        CompoundWord(final String surface, final String reading) {
            this.surface = surface;
            this.reading = reading;
        }
    }

    private String[] extractTags(final String[] tagFieldNames, final Function<String, String[]> tagExtractor) {
        final List<String> tagList = new ArrayList<>();
        for (final String tagFieldName : tagFieldNames) {
            tagList.addAll(Arrays.asList(tagExtractor.apply(tagFieldName)));
        }
        return tagList.toArray(new String[tagList.size()]);
    }

    private String[] extractRolesFromQueryLog(final String queryString, final String filterQueryString, final String roleFieldName) {
        final String[] roles1 = SuggestUtil.parseQuery(queryString, roleFieldName);
        final String[] roles2 = filterQueryString == null ? new String[0] : SuggestUtil.parseQuery(filterQueryString, roleFieldName);
        return Stream.concat(Arrays.stream(roles1), Arrays.stream(roles2)).toArray(String[]::new);
    }

    /**
     * The tokens of all chunks of a text, and the position in the list where the tokens of each chunk start.
     */
    private static final class ChunkedTokens {

        final List<AnalyzeToken> tokens = new ArrayList<>();

        /** For each chunk, the size of {@link #tokens} just before the tokens of the chunk were added. */
        final List<Integer> chunkStartIndices = new ArrayList<>();
    }

    /**
     * Analyzes the text chunk by chunk with optional reading support, and records the chunk of each token.
     * @param analyzer Analyzer
     * @param field Field
     * @param text Text
     * @param lang Language
     * @param useReading Whether to use reading analysis
     * @return The tokens, with the start position of every chunk
     */
    private ChunkedTokens analyzeTextByChunk(final SuggestAnalyzer analyzer, final String field, final String text, final String lang,
            final boolean useReading) {
        final ChunkedTokens chunkedTokens = new ChunkedTokens();
        forEachChunk(text, (chunk, isLast) -> {
            chunkedTokens.chunkStartIndices.add(chunkedTokens.tokens.size());
            processBuffer(analyzer, field, lang, useReading, chunkedTokens.tokens, chunk, isLast);
        });
        return chunkedTokens;
    }

    /**
     * Splits the text into chunks and passes each chunk to the handler. The text is split by white spaces, and a chunk is
     * closed when it gets longer than {@code maxAnalyzedContentLength}. A text without white spaces is a single chunk.
     * Every analysis of the text (tokens, readings, tokenizer stage) uses this method, so that all of them see the same chunks.
     * @param text Text
     * @param chunkHandler Handler of a chunk. The chunk is not trimmed and has a trailing space.
     */
    private void forEachChunk(final String text, final ChunkHandler chunkHandler) {
        final StringBuilder buf = new StringBuilder(maxAnalyzedContentLength);
        for (final String t : text.split("\\s")) {
            buf.append(t).append(' ');
            if (buf.length() > maxAnalyzedContentLength) {
                chunkHandler.handle(buf.toString(), false);
                buf.setLength(0);
            }
        }
        if (buf.length() > 0) {
            chunkHandler.handle(buf.toString(), true);
        }
    }

    private interface ChunkHandler {
        void handle(String chunk, boolean isLast);
    }

    /**
     * Process the chunk and add analyzed tokens.
     * @param analyzer Analyzer
     * @param field Field
     * @param lang Language
     * @param useReading Whether to use reading analysis
     * @param tokens Token list to add to
     * @param chunk Chunk of text
     * @param isLast Whether this is the last chunk
     */
    private void processBuffer(final SuggestAnalyzer analyzer, final String field, final String lang, final boolean useReading,
            final List<AnalyzeToken> tokens, final String chunk, final boolean isLast) {
        try {
            final List<AnalyzeToken> result =
                    useReading ? analyzer.analyzeAndReading(chunk.trim(), field, lang) : analyzer.analyze(chunk.trim(), field, lang);
            if (result != null) {
                tokens.addAll(result);
            }
        } catch (OpenSearchStatusException | IllegalStateException e) {
            final String lastPrefix = isLast ? "last " : "";
            final String typeDesc = useReading ? "reading " : "";
            if (logger.isDebugEnabled()) {
                logger.warn("Failed to analyze {}{}text: field={}, lang={}, textSize={}", lastPrefix, typeDesc, field, lang, chunk.length(),
                        e);
            } else {
                logger.warn("Failed to analyze {}{}text: field={}, lang={}, textSize={}, error={}", lastPrefix, typeDesc, field, lang,
                        chunk.length(), e.getMessage());
            }
        }
    }

    /**
     * Get field values.
     * @param document Document
     * @param fieldName Field name
     * @return Field values
     */
    protected String[] getFieldValues(final Map<String, Object> document, final String fieldName) {
        final Object value = document.get(fieldName);
        if (value instanceof String) {
            return new String[] { value.toString() };
        }
        if (value instanceof String[]) {
            return (String[]) value;
        }
        if (value instanceof List) {
            return ((List<?>) value).stream().map(Object::toString).toArray(String[]::new);
        }
        if (value != null) {
            return new String[] { value.toString() };
        }

        return new String[0];
    }

    /**
     * Excludes a search word by the rules independent of the language, and counts it. Used by both entry points of the search words
     * ({@link #parseSearchWords} and {@link #parseQueryLog}). The length rules are not applied, so that the history of {@code ai}
     * and {@code 月} is kept.
     * @param searchWord The search word. null is not excluded here, but left to the caller as before
     * @return True if the filter is enabled and the word is excluded
     */
    private boolean isExcludedByFragmentFilter(final String searchWord) {
        if (!fragmentFilterEnabled || searchWord == null) {
            return false;
        }
        final FragmentExclusion exclusion = findLanguageIndependentExclusion(searchWord);
        if (exclusion == null) {
            return false;
        }
        excludedSearchWordCounts.get(exclusion).incrementAndGet();
        return true;
    }

    /**
     * Check if the search word is excluded.
     * @param searchWord Search word
     * @param field Field
     * @param langs Languages
     * @param analyzer Analyzer
     * @return True if the search word is excluded
     */
    protected boolean isExcludeSearchword(final String searchWord, final String field, final String[] langs,
            final SuggestAnalyzer analyzer) {
        // Checked before the analyzer, so that the analysis request is saved. null is left to the analyzer as before.
        if (isExcludedByFragmentFilter(searchWord)) {
            return true;
        }
        if (langs == null || langs.length == 0) {
            final List<AnalyzeToken> tokens = analyzer.analyze(searchWord, "", null);
            return tokens == null || tokens.size() == 0;
        }
        for (final String lang : langs) {
            final List<AnalyzeToken> tokens = analyzer.analyze(searchWord, field, lang);
            if (tokens != null && tokens.size() > 0) {
                return false;
            }
        }
        return true;

    }
}
