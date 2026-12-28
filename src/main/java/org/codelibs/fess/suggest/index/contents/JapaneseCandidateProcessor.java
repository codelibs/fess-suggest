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

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * The candidate rules for Japanese text analyzed by Kuromoji. See {@link DefaultContentsParser} for the rules and the system properties.
 */
class JapaneseCandidateProcessor implements SuggestionCandidateProcessor {

    private final boolean fragmentFilterEnabled;

    private final JapaneseFragmentFilter fragmentFilter;

    private final List<CompoundWordExtractor> compoundWordExtractors;

    JapaneseCandidateProcessor(final JapaneseCandidateOptions options) {
        fragmentFilterEnabled = options.fragmentFilterEnabled();
        fragmentFilter = new JapaneseFragmentFilter(options.latinShortEnabled(), options.singleHanEnabled());
        final CompoundRunJoiner runJoiner =
                new CompoundRunJoiner(options.compoundMaxTokens(), options.compoundMaxLength(), options.compoundBreakCodePoints(),
                        options.compoundBreakTokens(), this::isTrimmedAtCompoundEnd, KuromojiTokens::readingOrLowerCaseSurfaceOf);
        compoundWordExtractors = List.of(new JapaneseNounCompoundExtractor(runJoiner), new JapaneseNumericCompoundExtractor(runJoiner));
    }

    @Override
    public FragmentExclusion findDocumentWordExclusion(final String word, final String lang) {
        return fragmentFilterEnabled ? fragmentFilter.findExclusion(word, lang) : null;
    }

    // Only the head rule is used: the other rules are for a single token (latin.short would drop a compound word of 2 letters).
    @Override
    public FragmentExclusion findCompoundWordExclusion(final String surface, final String lang) {
        final FragmentExclusion exclusion = findDocumentWordExclusion(surface, lang);
        return exclusion == FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD ? exclusion : null;
    }

    @Override
    public FragmentExclusion findSearchWordExclusion(final String word) {
        return fragmentFilterEnabled ? JapaneseFragmentFilter.findLanguageIndependentExclusion(word) : null;
    }

    @Override
    public boolean isInflectedForm(final AnalyzeToken stageToken) {
        return KuromojiTokens.isInflectedAdjective(stageToken);
    }

    @Override
    public List<CompoundWordExtractor> compoundWordExtractors() {
        return compoundWordExtractors;
    }

    // The tokenizer gives some ASCII symbols (such as ".", "-" and ")") a part of speech of the compound words, and at an end of a word
    // they make noises like "place-" or "(@name)". The small tsu and the long vowel marks follow the fragment filter. Only the ends are
    // trimmed, so that a word such as ぴー先生 is kept.
    private boolean isTrimmedAtCompoundEnd(final AnalyzeToken token) {
        return AnalyzeTokens.isSymbolToken(token) || fragmentFilterEnabled && JapaneseFragmentFilter.isSokuonChouonOnly(token.getTerm());
    }
}
