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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWord;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * Joins the maximal runs of adjacent tokens into compound words. It does not depend on a language or a tokenizer: which tokens can be
 * in a run, which are removed at the ends of a run, and the reading of a token are given to it. A run is used only when it has 2 to
 * the max number of tokens and its surface is up to the max number of characters (all counted after the tokens at both ends are
 * removed).
 *
 * <p>A token whose surface has a break character ({@code fess.suggest.compound.break.chars}), or whose
 * surface is exactly equal to a break token ({@code fess.suggest.compound.break.tokens}), is a
 * break token. Like a token that is not a target, it is not put in any run and it ends the run before it, so the runs before
 * and after it are evaluated independently. The token is never cut: a token such as {@code (@} or {@code .)} is a break token
 * as a whole, while a token that only contains a break token in its surface is not one, because only an exact match counts. Cutting a
 * run is the normal behavior, so it is not counted as a degradation.</p>
 *
 * <p>The tokens at both ends of a run that are not used there are removed before the run is checked. The tokens inside the run are
 * kept.</p>
 *
 * <p>The offsets of the tokens are positions in the original text, while {@code charFilteredText} has been changed by
 * the char filters and can have a different length. So the offsets are used only for the adjacency of the tokens,
 * and never applied to {@code charFilteredText}. The existence of a compound word is checked by {@code contains},
 * which is a necessary condition only (the same string may exist at another position).</p>
 */
class CompoundRunJoiner {

    private final int maxTokens;

    private final int maxLength;

    private final Set<Integer> breakCodePoints;

    private final Set<String> breakTokens;

    private final Predicate<AnalyzeToken> isTrimmedAtEnd;

    private final Function<AnalyzeToken, String> readingOf;

    /**
     * @param maxTokens The max number of tokens in a compound word
     * @param maxLength The max number of characters in a compound word
     * @param breakCodePoints The code points of the break characters
     * @param breakTokens The surfaces of the break tokens
     * @param isTrimmedAtEnd Whether a token is removed from the ends of a run
     * @param readingOf The reading of a token, not null
     */
    CompoundRunJoiner(final int maxTokens, final int maxLength, final Set<Integer> breakCodePoints, final Set<String> breakTokens,
            final Predicate<AnalyzeToken> isTrimmedAtEnd, final Function<AnalyzeToken, String> readingOf) {
        this.maxTokens = maxTokens;
        this.maxLength = maxLength;
        this.breakCodePoints = breakCodePoints;
        this.breakTokens = breakTokens;
        this.isTrimmedAtEnd = isTrimmedAtEnd;
        this.readingOf = readingOf;
    }

    /**
     * Joins the maximal runs of adjacent joinable tokens. A break token and a token with invalid offsets end a run.
     *
     * @param tokens The tokens of the tokenizer stage
     * @param charFilteredText The text after the char filters
     * @param joinable Whether the token at the index can be in a run
     * @param startsRun Whether the token at the index must not be joined with the token before it
     * @param wanted Whether a run (after the tokens at both ends are removed) is used
     * @param degradations The causes why a run of tokens is not used are added to this set
     * @return The words
     */
    List<CompoundWord> join(final List<AnalyzeToken> tokens, final String charFilteredText, final IntPredicate joinable,
            final IntPredicate startsRun, final Predicate<List<AnalyzeToken>> wanted, final Set<CompoundDegradation> degradations) {
        final List<CompoundWord> compoundWords = new ArrayList<>();
        final List<AnalyzeToken> run = new ArrayList<>();
        AnalyzeToken prev = null;
        for (int i = 0; i < tokens.size(); i++) {
            final AnalyzeToken token = tokens.get(i);
            final boolean validOffsets = AnalyzeTokens.hasValidOffsets(token, prev);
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
            final boolean continuesRun = run.isEmpty() || !startsRun.test(i) && AnalyzeTokens.isAdjacent(run.get(run.size() - 1), token);
            if (!continuesRun) {
                flushRun(run, charFilteredText, wanted, compoundWords, degradations);
            }
            run.add(token);
        }
        flushRun(run, charFilteredText, wanted, compoundWords, degradations);
        return compoundWords;
    }

    /** True if the surface is a break token or has a break character. Such a token is not put in any run. */
    boolean isBreakToken(final AnalyzeToken token) {
        final String term = token.getTerm();
        return breakTokens.contains(term) || term.codePoints().anyMatch(breakCodePoints::contains);
    }

    /**
     * Makes a compound word from the run if the run is valid and wanted, and clears the run.
     */
    private void flushRun(final List<AnalyzeToken> run, final String charFilteredText, final Predicate<List<AnalyzeToken>> wanted,
            final List<CompoundWord> compoundWords, final Set<CompoundDegradation> degradations) {
        try {
            // Trimmed before every check, so that the limits and the text check are applied to the words that are really generated.
            final List<AnalyzeToken> trimmedRun = trimEndTokens(run);
            // Before the limits, so that a run that is not wanted is not counted as a degradation.
            if (trimmedRun.size() < 2 || !wanted.test(trimmedRun)) {
                return;
            }
            if (trimmedRun.size() > maxTokens) {
                degradations.add(CompoundDegradation.OVER_LIMIT);
                return;
            }
            final String rawSurface = trimmedRun.stream().map(AnalyzeToken::getTerm).collect(Collectors.joining());
            if (!charFilteredText.contains(rawSurface)) {
                degradations.add(CompoundDegradation.TEXT_MISMATCH);
                return;
            }
            final String surface = rawSurface.toLowerCase(Locale.ROOT);
            if (surface.length() > maxLength) {
                degradations.add(CompoundDegradation.OVER_LIMIT);
                return;
            }
            compoundWords.add(new CompoundWord(surface, joinReadings(trimmedRun)));
        } finally {
            run.clear();
        }
    }

    /**
     * Removes the tokens that are not used at an end of a word from both ends of the run. The tokens inside the run are kept.
     * @return A view of the run without these tokens at both ends. It is invalid after the run is changed.
     */
    private List<AnalyzeToken> trimEndTokens(final List<AnalyzeToken> run) {
        int fromIndex = 0;
        int toIndex = run.size();
        while (fromIndex < toIndex && isTrimmedAtEnd.test(run.get(fromIndex))) {
            fromIndex++;
        }
        while (fromIndex < toIndex && isTrimmedAtEnd.test(run.get(toIndex - 1))) {
            toIndex--;
        }
        return run.subList(fromIndex, toIndex);
    }

    /**
     * Joins the readings of the tokens. A reading is given for every token, so the result is never null, and the reading converter
     * (which sends analysis requests) is not called for the compound word.
     * @return The joined reading
     */
    private String joinReadings(final List<AnalyzeToken> run) {
        final StringBuilder reading = new StringBuilder();
        for (final AnalyzeToken token : run) {
            reading.append(readingOf.apply(token));
        }
        return reading.toString();
    }
}
