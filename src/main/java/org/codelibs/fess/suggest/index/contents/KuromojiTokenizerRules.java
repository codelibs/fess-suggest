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

import org.codelibs.fess.suggest.index.contents.SuggestionCandidateProcessor.CompoundWordExtractor;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * The judgments that depend on the attributes Kuromoji gives to the tokens of the tokenizer stage. The language of the document is not
 * used, because the analyzer of any language can be Kuromoji. For the tokens without the attributes, nothing is judged as inflected
 * and no compound word is extracted.
 */
class KuromojiTokenizerRules {

    private final boolean fragmentFilterEnabled;

    private final List<CompoundWordExtractor> compoundWordExtractors;

    KuromojiTokenizerRules(final CandidateOptions options) {
        fragmentFilterEnabled = options.fragmentFilterEnabled();
        final CompoundRunJoiner runJoiner =
                new CompoundRunJoiner(options.compoundMaxTokens(), options.compoundMaxLength(), options.compoundBreakCodePoints(),
                        options.compoundBreakTokens(), this::isTrimmedAtCompoundEnd, KuromojiTokens::readingOrLowerCaseSurfaceOf);
        compoundWordExtractors = List.of(new JapaneseNounCompoundExtractor(runJoiner), new JapaneseNumericCompoundExtractor(runJoiner));
    }

    boolean isInflectedForm(final AnalyzeToken stageToken) {
        return KuromojiTokens.isInflectedAdjective(stageToken);
    }

    /**
     * Returns the extractors of the compound words: the one of the nouns, then the one of the words with numbers.
     * @return The extractors
     */
    List<CompoundWordExtractor> compoundWordExtractors() {
        return compoundWordExtractors;
    }

    // The tokenizer gives some ASCII symbols (such as ".", "-" and ")") a part of speech of the compound words, and at an end of a word
    // they make noises like "place-" or "(@name)". The small tsu and the long vowel marks follow the fragment filter. Only the ends are
    // trimmed, so that a word such as ぴー先生 is kept.
    private boolean isTrimmedAtCompoundEnd(final AnalyzeToken token) {
        return AnalyzeTokens.isSymbolToken(token) || fragmentFilterEnabled && AnalyzeTokens.isSokuonChouonOnly(token.getTerm());
    }
}
