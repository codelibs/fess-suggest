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
import java.util.Map;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWord;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/** Tokens of the tokenizer stage for the tests of the compound words. */
final class CompoundTestTokens {

    static final String NOUN = "名詞-一般";

    static final String NUMBER = "名詞-数";

    static final String SUFFIX = "名詞-接尾-一般";

    static final String COUNTER = "名詞-接尾-助数詞";

    static final String SYMBOL = "記号-一般";

    private CompoundTestTokens() {
    }

    /** Adjacent tokens, each given as {@code {term, partOfSpeech}}. */
    static List<AnalyzeToken> tokens(final String[]... termsAndPartsOfSpeech) {
        final List<AnalyzeToken> tokens = new ArrayList<>();
        int offset = 0;
        for (final String[] termAndPartOfSpeech : termsAndPartsOfSpeech) {
            final String term = termAndPartOfSpeech[0];
            tokens.add(new AnalyzeToken(term, tokens.size(), offset, offset + term.length(), 1, "word",
                    Map.of("partOfSpeech", termAndPartOfSpeech[1])));
            offset += term.length();
        }
        return tokens;
    }

    static String[] t(final String term, final String partOfSpeech) {
        return new String[] { term, partOfSpeech };
    }

    static String textOf(final List<AnalyzeToken> tokens) {
        return tokens.stream().map(AnalyzeToken::getTerm).collect(Collectors.joining());
    }

    static List<String> surfacesOf(final List<CompoundWord> compoundWords) {
        return compoundWords.stream().map(CompoundWord::surface).collect(Collectors.toList());
    }
}
