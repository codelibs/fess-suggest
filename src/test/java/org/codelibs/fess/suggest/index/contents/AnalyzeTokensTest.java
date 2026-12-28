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

import java.util.List;
import java.util.Map;

import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

public class AnalyzeTokensTest {

    private static AnalyzeToken token(final String term, final int startOffset, final int endOffset) {
        return new AnalyzeToken(term, 0, startOffset, endOffset, 1, "word", Map.of());
    }

    @Test
    public void test_hasValidOffsets() {
        final AnalyzeToken prev = token("ab", 0, 2);

        assertTrue(AnalyzeTokens.hasValidOffsets(token("ab", 0, 2), null));
        assertTrue(AnalyzeTokens.hasValidOffsets(token("c", 2, 3), prev));
        assertTrue(AnalyzeTokens.hasValidOffsets(token("d", 3, 4), prev));
        assertFalse(AnalyzeTokens.hasValidOffsets(token("b", 1, 2), prev));
        assertFalse(AnalyzeTokens.hasValidOffsets(token("a", -1, 1), null));
        assertFalse(AnalyzeTokens.hasValidOffsets(token("a", 1, 1), null));
    }

    @Test
    public void test_isAdjacent() {
        assertTrue(AnalyzeTokens.isAdjacent(token("a", 0, 1), token("b", 1, 2)));
        assertFalse(AnalyzeTokens.isAdjacent(token("a", 0, 1), token("b", 2, 3)));
    }

    @Test
    public void test_areNeighbors() {
        final List<AnalyzeToken> tokens = List.of(token("a", 0, 1), token("b", 1, 2), token("c", 3, 4));

        assertTrue(AnalyzeTokens.areNeighbors(tokens, 0, 1));
        assertTrue(AnalyzeTokens.areNeighbors(tokens, 1, 0));
        assertFalse(AnalyzeTokens.areNeighbors(tokens, 1, 2));
        assertFalse(AnalyzeTokens.areNeighbors(tokens, 0, -1));
        assertFalse(AnalyzeTokens.areNeighbors(tokens, 2, 3));
    }

    @Test
    public void test_findNeighborIndex_skipsOneWhiteSpace() {
        final List<AnalyzeToken> tokens = List.of(token("a", 0, 1), token(" ", 1, 2), token("b", 2, 3));

        assertEquals(2, AnalyzeTokens.findNeighborIndex(tokens, 0, 1));
        assertEquals(0, AnalyzeTokens.findNeighborIndex(tokens, 2, -1));
        assertEquals(-1, AnalyzeTokens.findNeighborIndex(tokens, 0, -1));
        assertEquals(-1, AnalyzeTokens.findNeighborIndex(tokens, 2, 1));
    }

    @Test
    public void test_findNeighborIndex_noTokenAfterWhiteSpaceOrGap() {
        assertEquals(-1, AnalyzeTokens.findNeighborIndex(List.of(token("a", 0, 1), token(" ", 1, 2)), 0, 1));
        assertEquals(-1, AnalyzeTokens.findNeighborIndex(List.of(token("a", 0, 1), token("b", 2, 3)), 0, 1));
    }

    @Test
    public void test_findNeighborIndex_doesNotSkipTwoWhiteSpaces() {
        final List<AnalyzeToken> tokens = List.of(token("a", 0, 1), token(" ", 1, 2), token(" ", 2, 3), token("b", 3, 4));

        // The second white space is returned, not the token after it.
        assertEquals(2, AnalyzeTokens.findNeighborIndex(tokens, 0, 1));
    }

    @Test
    public void test_isOneWhiteSpace() {
        assertTrue(AnalyzeTokens.isOneWhiteSpace(token(" ", 0, 1)));
        assertFalse(AnalyzeTokens.isOneWhiteSpace(token("  ", 0, 2)));
        assertFalse(AnalyzeTokens.isOneWhiteSpace(token("a", 0, 1)));
    }

    @Test
    public void test_isSokuonChouonOnly() {
        assertTrue(AnalyzeTokens.isSokuonChouonOnly("ッっーｰｯ"));
        assertTrue(AnalyzeTokens.isSokuonChouonOnly(""));
        assertFalse(AnalyzeTokens.isSokuonChouonOnly("メー"));
    }

    @Test
    public void test_symbols() {
        assertTrue(AnalyzeTokens.isSymbolToken(token("-", 0, 1)));
        assertFalse(AnalyzeTokens.isSymbolToken(token("ー", 0, 1)));
        assertFalse(AnalyzeTokens.isSymbolToken(token("a-", 0, 2)));
        assertTrue(AnalyzeTokens.hasNoLetterOrDigit("😀"));
        assertTrue(AnalyzeTokens.hasNoLetterOrDigit(""));
        assertFalse(AnalyzeTokens.hasNoLetterOrDigit("𠮷"));
    }
}
