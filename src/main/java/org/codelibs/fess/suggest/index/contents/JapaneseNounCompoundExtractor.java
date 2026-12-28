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

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWord;
import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWordExtractor;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * Extracts the compound words of nouns from the tokens of the tokenizer stage: the maximal runs of adjacent tokens
 * whose part of speech is a target, with 2 to {@code fess.suggest.compound.max.tokens} tokens and a surface up to
 * {@code fess.suggest.compound.max.length} characters (all counted after the symbol tokens at both ends are removed).
 *
 * <p>See {@link CompoundRunJoiner} for how a run is ended and checked.</p>
 */
class JapaneseNounCompoundExtractor implements CompoundWordExtractor {

    private final CompoundRunJoiner runJoiner;

    JapaneseNounCompoundExtractor(final CompoundRunJoiner runJoiner) {
        this.runJoiner = runJoiner;
    }

    @Override
    public List<CompoundWord> extract(final List<AnalyzeToken> tokens, final String charFilteredText,
            final Set<CompoundDegradation> degradations) {
        return runJoiner.join(tokens, charFilteredText, index -> KuromojiTokens.isCompoundTarget(tokens.get(index)), index -> false,
                run -> true, degradations);
    }
}
