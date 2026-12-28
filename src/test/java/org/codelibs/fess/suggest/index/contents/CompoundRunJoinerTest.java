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

import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.surfacesOf;
import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWord;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

public class CompoundRunJoinerTest {

    private final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);

    private static CompoundRunJoiner joiner(final int maxTokens, final int maxLength) {
        return new CompoundRunJoiner(maxTokens, maxLength, Set.of((int) '('), Set.of("and"), token -> "-".equals(token.getTerm()),
                token -> "[" + token.getTerm() + "]");
    }

    private static AnalyzeToken token(final String term, final int startOffset) {
        return new AnalyzeToken(term, 0, startOffset, startOffset + term.length(), 1, "word", null);
    }

    private static List<AnalyzeToken> adjacentTokens(final String... terms) {
        final List<AnalyzeToken> tokens = new ArrayList<>();
        int offset = 0;
        for (final String term : terms) {
            tokens.add(token(term, offset));
            offset += term.length();
        }
        return tokens;
    }

    private List<CompoundWord> joinAll(final CompoundRunJoiner joiner, final List<AnalyzeToken> tokens) {
        return joiner.join(tokens, CompoundTestTokens.textOf(tokens), index -> true, index -> false, run -> true, degradations);
    }

    @Test
    public void test_join_lowerCasesSurfaceAndJoinsReadings() {
        final List<CompoundWord> words = joinAll(joiner(5, 20), adjacentTokens("Foo", "Bar"));

        assertEquals(List.of(new CompoundWord("foobar", "[Foo][Bar]")), words);
        assertEquals(Set.of(), degradations);
    }

    @Test
    public void test_join_runsEndAtGapBreakAndRunStart() {
        final List<AnalyzeToken> withGap = List.of(token("aa", 0), token("bb", 2), token("cc", 5), token("dd", 7));
        assertEquals(List.of("aabb", "ccdd"),
                surfacesOf(joiner(5, 20).join(withGap, "aabb ccdd", index -> true, index -> false, run -> true, degradations)));

        assertEquals(List.of("aabb", "ccdd"), surfacesOf(joinAll(joiner(5, 20), adjacentTokens("aa", "bb", "and", "cc", "dd"))));
        assertEquals(List.of("aabb", "ccdd"), surfacesOf(joinAll(joiner(5, 20), adjacentTokens("aa", "bb", "(x", "cc", "dd"))));

        final List<AnalyzeToken> tokens = adjacentTokens("aa", "bb", "cc", "dd");
        assertEquals(List.of("aabb", "ccdd"),
                surfacesOf(joiner(5, 20).join(tokens, "aabbccdd", index -> true, index -> index == 2, run -> true, degradations)));
        assertEquals(Set.of(), degradations);
    }

    @Test
    public void test_join_notJoinableTokenEndsRun() {
        final List<AnalyzeToken> tokens = adjacentTokens("aa", "bb", "x", "cc", "dd");

        assertEquals(List.of("aabb", "ccdd"),
                surfacesOf(joiner(5, 20).join(tokens, "aabbxccdd", index -> index != 2, index -> false, run -> true, degradations)));
        assertEquals(Set.of(), degradations);
    }

    @Test
    public void test_join_breakTokenMatchesOnlyExactly() {
        assertEquals(List.of("aaandroid"), surfacesOf(joinAll(joiner(5, 20), adjacentTokens("aa", "android"))));
    }

    @Test
    public void test_join_wantedReceivesTrimmedRun() {
        final List<List<String>> checkedRuns = new ArrayList<>();
        final List<AnalyzeToken> tokens = adjacentTokens("-", "aa", "bb", "-");

        joiner(5, 20).join(tokens, "-aabb-", index -> true, index -> false,
                run -> checkedRuns.add(run.stream().map(AnalyzeToken::getTerm).collect(Collectors.toList())), degradations);

        assertEquals(List.of(List.of("aa", "bb")), checkedRuns);
    }

    @Test
    public void test_join_trimsBothEndsOnly() {
        assertEquals(List.of("aa-bb"), surfacesOf(joinAll(joiner(5, 20), adjacentTokens("-", "aa", "-", "bb", "-"))));
        assertEquals(List.of(), joinAll(joiner(5, 20), adjacentTokens("-", "aa", "-")));
    }

    @Test
    public void test_join_limits() {
        assertEquals(List.of(), joinAll(joiner(2, 20), adjacentTokens("aa", "bb", "cc")));
        assertEquals(Set.of(CompoundDegradation.OVER_LIMIT), degradations);
        degradations.clear();

        assertEquals(List.of(), joinAll(joiner(5, 3), adjacentTokens("aa", "bb")));
        assertEquals(Set.of(CompoundDegradation.OVER_LIMIT), degradations);
    }

    @Test
    public void test_join_exactlyAtLimits_isUsed() {
        assertEquals(List.of("aabb"), surfacesOf(joinAll(joiner(2, 4), adjacentTokens("aa", "bb"))));
        assertEquals(Set.of(), degradations);
    }

    @Test
    public void test_join_unwantedRun_isNotDegradation() {
        final List<AnalyzeToken> tokens = adjacentTokens("aa", "bb", "cc");

        assertEquals(List.of(), joiner(2, 20).join(tokens, "aabbcc", index -> true, index -> false, run -> false, degradations));
        assertEquals(Set.of(), degradations);
    }

    @Test
    public void test_join_textMismatch() {
        assertEquals(List.of(),
                joiner(5, 20).join(adjacentTokens("aa", "bb"), "aa bb", index -> true, index -> false, run -> true, degradations));
        assertEquals(Set.of(CompoundDegradation.TEXT_MISMATCH), degradations);
    }

    @Test
    public void test_join_invalidOffsetEndsRun() {
        final List<AnalyzeToken> tokens = List.of(token("aa", 0), token("bb", 2), token("cc", 1));

        assertEquals(List.of("aabb"),
                surfacesOf(joiner(5, 20).join(tokens, "aabbcc", index -> true, index -> false, run -> true, degradations)));
        assertEquals(Set.of(CompoundDegradation.INVALID_OFFSET), degradations);
    }
}
