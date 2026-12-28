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

import java.util.List;
import java.util.Set;

import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * Checks of the offsets and the surfaces of tokens, which do not depend on a language or a tokenizer.
 */
final class AnalyzeTokens {

    /** The small tsu and the long vowel marks. The long vowel mark is a letter, so it is not excluded by the symbol rule. */
    private static final Set<Integer> SOKUON_CHOUON_CODE_POINTS = Set.of((int) 'ッ', (int) 'っ', (int) 'ー', (int) 'ｰ', (int) 'ｯ');

    private AnalyzeTokens() {
    }

    /**
     * True if the offsets of the token are {@code 0 <= start < end} and do not overlap the previous token.
     * @param token The token
     * @param prev The token before it, or null if it is the first one
     * @return True if the offsets are valid
     */
    static boolean hasValidOffsets(final AnalyzeToken token, final AnalyzeToken prev) {
        final boolean validRange = 0 <= token.getStartOffset() && token.getStartOffset() < token.getEndOffset();
        return validRange && (prev == null || prev.getEndOffset() <= token.getStartOffset());
    }

    /** True if the next token starts where the token ends. */
    static boolean isAdjacent(final AnalyzeToken token, final AnalyzeToken nextToken) {
        return token.getEndOffset() == nextToken.getStartOffset();
    }

    /** True if both indexes, which differ by 1, are in the list and their tokens are adjacent. */
    static boolean areNeighbors(final List<AnalyzeToken> tokens, final int index, final int otherIndex) {
        final int first = Math.min(index, otherIndex);
        return first >= 0 && first + 1 < tokens.size() && isAdjacent(tokens.get(first), tokens.get(first + 1));
    }

    /**
     * The index of the token next to the one at {@code index}, skipping one white space.
     * @param tokens The tokens
     * @param index The index of the token to look from
     * @param step -1 to look before the token, 1 to look after it
     * @return The index, or -1 if there is no adjacent token
     */
    static int findNeighborIndex(final List<AnalyzeToken> tokens, final int index, final int step) {
        int candidate = index + step;
        if (areNeighbors(tokens, index, candidate) && isOneWhiteSpace(tokens.get(candidate))) {
            candidate += step;
        }
        return areNeighbors(tokens, candidate - step, candidate) ? candidate : -1;
    }

    /** True if the surface of the token is one white space. */
    static boolean isOneWhiteSpace(final AnalyzeToken token) {
        return token.getTerm().length() == 1 && token.getTerm().isBlank();
    }

    /** True if the surface of the token has no letter or digit. */
    static boolean isSymbolToken(final AnalyzeToken token) {
        return hasNoLetterOrDigit(token.getTerm());
    }

    /**
     * Returns true if the word consists only of the small tsu and the long vowel marks.
     * @param word The word
     * @return True for such a word, and for an empty word
     */
    static boolean isSokuonChouonOnly(final String word) {
        return word.codePoints().allMatch(SOKUON_CHOUON_CODE_POINTS::contains);
    }

    // Checked by code points, so that a surrogate pair of a letter is a letter. The long vowel mark (U+30FC) is a letter.
    static boolean hasNoLetterOrDigit(final String word) {
        return word.codePoints().noneMatch(Character::isLetterOrDigit);
    }
}
