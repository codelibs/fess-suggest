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

import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntPredicate;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWord;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWordExtractor;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * Extracts the words with numbers (for example {@code iphone17}, {@code 2026年度予算}). They are the same maximal runs as
 * those of {@link JapaneseNounCompoundExtractor}, except that a run also has the numbers of ASCII digits and {@code 年} / {@code 年度} /
 * {@code 年代} just after them. Only a run that has such a number is used, so the same words are not generated twice from the same position.
 * See {@code planNumberGroup} for the numbers that are excluded.
 */
class JapaneseNumericCompoundExtractor implements CompoundWordExtractor {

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

    private final CompoundRunJoiner runJoiner;

    JapaneseNumericCompoundExtractor(final CompoundRunJoiner runJoiner) {
        this.runJoiner = runJoiner;
    }

    @Override
    public List<CompoundWord> extract(final List<AnalyzeToken> tokens, final String charFilteredText,
            final Set<CompoundDegradation> degradations) {
        final NumericRunPlan plan = planNumericRuns(tokens);
        final IntPredicate joinable = index -> {
            final AnalyzeToken token = tokens.get(index);
            if (plan.excluded.get(index) || hasAnyCharOf(token, RANGE_SYMBOLS)) {
                return false;
            }
            return KuromojiTokens.isCompoundTarget(token) || KuromojiTokens.isAsciiNumber(token) || isYearOfNumber(tokens, index, plan);
        };
        return runJoiner.join(tokens, charFilteredText, joinable, plan.runStarts::get, this::isWordWithNumber, degradations);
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
            if (KuromojiTokens.isNumber(tokens.get(index))) {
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
        for (int i = firstIndex + 1; i < tokens.size() && AnalyzeTokens.isAdjacent(tokens.get(i - 1), tokens.get(i)); i++) {
            if (KuromojiTokens.isNumber(tokens.get(i))) {
                lastIndex = i;
            } else if (!isSymbolBetweenNumbers(tokens.get(i)) || isNumberSeparator(tokens.get(i))
                    || runJoiner.isBreakToken(tokens.get(i))) {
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
                firstIndex > 0 && AnalyzeTokens.isAdjacent(tokens.get(firstIndex - 1), tokens.get(firstIndex)) ? tokens.get(firstIndex - 1)
                        : null;
        final int nextIndex = lastIndex + 1;
        final AnalyzeToken next =
                nextIndex < tokens.size() && AnalyzeTokens.isAdjacent(tokens.get(lastIndex), tokens.get(nextIndex)) ? tokens.get(nextIndex)
                        : null;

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
        final String nextPartOfSpeech = KuromojiTokens.partOfSpeechOf(next);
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
        final int nextIndex = AnalyzeTokens.findNeighborIndex(tokens, lastIndex, 1);
        if (nextIndex < 0) {
            return -1;
        }
        final int qualifiedDollarIndex = findQualifiedDollarIndex(tokens, nextIndex);
        final int currencyIndex = qualifiedDollarIndex >= 0 ? qualifiedDollarIndex
                : CURRENCIES_AFTER_NUMBER.contains(upperCaseTermOf(tokens.get(nextIndex))) ? nextIndex : -1;
        if (currencyIndex < 0) {
            return -1;
        }
        final boolean spaced = AnalyzeTokens.isOneWhiteSpace(tokens.get(lastIndex + 1));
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
        for (int i = index; isDollarQualifier(tokens.get(i)) && AnalyzeTokens.areNeighbors(tokens, i, i + 1); i++) {
            if (DOLLARS_AFTER_QUALIFIER.contains(tokens.get(i + 1).getTerm())) {
                return i + 1;
            }
        }
        return -1;
    }

    private boolean isDollarQualifier(final AnalyzeToken token) {
        return COUNTRY.equals(KuromojiTokens.partOfSpeechOf(token)) || DOLLAR_QUALIFIERS.contains(upperCaseTermOf(token));
    }

    /**
     * Finds the currency before the number at {@code index}, also over one white space (such as {@code ¥ 3,000}).
     * @return The index of the currency, or -1 if there is none
     */
    private int findCurrencyBefore(final List<AnalyzeToken> tokens, final int index) {
        final int candidate = AnalyzeTokens.findNeighborIndex(tokens, index, -1);
        return candidate >= 0 && CURRENCIES_BEFORE_NUMBER.contains(upperCaseTermOf(tokens.get(candidate))) ? candidate : -1;
    }

    /** True if a number is next to the token at {@code index}, also over one white space. */
    private boolean isFollowedByNumber(final List<AnalyzeToken> tokens, final int index) {
        final int nextIndex = AnalyzeTokens.findNeighborIndex(tokens, index, 1);
        return nextIndex >= 0 && KuromojiTokens.isNumber(tokens.get(nextIndex));
    }

    private static String upperCaseTermOf(final AnalyzeToken token) {
        return token.getTerm().toUpperCase(Locale.ROOT);
    }

    private static boolean isNumberSeparator(final AnalyzeToken token) {
        return token.getTerm().isBlank() || NUMBER_SEPARATING_PUNCTUATIONS.contains(token.getTerm())
                || CURRENCIES_BEFORE_NUMBER.contains(token.getTerm());
    }

    private boolean isSymbolBetweenNumbers(final AnalyzeToken token) {
        return AnalyzeTokens.isSymbolToken(token) || token.getTerm().chars().allMatch(c -> LONG_VOWEL_MARKS.indexOf(c) >= 0);
    }

    private static boolean hasAnyCharOf(final AnalyzeToken token, final String chars) {
        return token.getTerm().chars().anyMatch(c -> chars.indexOf(c) >= 0);
    }

    /** True if the group has both kanji numerals and ASCII digits, or a symbol of a date or a range. */
    private boolean isPartlyKanjiOrDateOrRange(final List<AnalyzeToken> numberGroup) {
        final boolean hasAsciiNumber = numberGroup.stream().anyMatch(KuromojiTokens::isAsciiNumber);
        final boolean hasKanjiNumber =
                numberGroup.stream().anyMatch(token -> KuromojiTokens.isNumber(token) && !KuromojiTokens.isAsciiNumber(token));
        return hasAsciiNumber && hasKanjiNumber || numberGroup.stream().anyMatch(token -> hasAnyCharOf(token, DATE_AND_RANGE_SYMBOLS));
    }

    private boolean isYearOfNumber(final List<AnalyzeToken> tokens, final int index, final NumericRunPlan plan) {
        return index > 0 && YEAR_SUFFIXES.contains(tokens.get(index).getTerm()) && KuromojiTokens.isAsciiNumber(tokens.get(index - 1))
                && !plan.excluded.get(index - 1) && AnalyzeTokens.isAdjacent(tokens.get(index - 1), tokens.get(index));
    }

    /** True if the run has a number of ASCII digits and a token other than numbers, symbols and long vowel marks. */
    private boolean isWordWithNumber(final List<AnalyzeToken> run) {
        return run.stream().anyMatch(KuromojiTokens::isAsciiNumber)
                && run.stream().anyMatch(token -> !KuromojiTokens.isNumber(token) && !isSymbolBetweenNumbers(token));
    }

    private static boolean isAsciiLetters(final String term) {
        return term.chars().allMatch(c -> c < 0x80 && Character.isLetter(c));
    }
}
