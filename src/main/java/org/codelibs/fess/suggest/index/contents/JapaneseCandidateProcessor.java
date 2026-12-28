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

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;

/**
 * The candidate rules for Japanese: the length and head rules are added to the rules that do not depend on a language. See
 * {@link DefaultContentsParser} for the rules and the system properties.
 */
class JapaneseCandidateProcessor extends DefaultCandidateProcessor {

    private final JapaneseFragmentFilter fragmentFilter;

    JapaneseCandidateProcessor(final CandidateOptions options, final KuromojiTokenizerRules tokenizerRules) {
        super(options, tokenizerRules);
        fragmentFilter = new JapaneseFragmentFilter(options.latinShortEnabled(), options.singleHanEnabled());
    }

    // The rules independent of the language come first, so that an empty word does not reach the rules of Japanese.
    @Override
    public FragmentExclusion findDocumentWordExclusion(final String word) {
        final FragmentExclusion languageIndependentReason = super.findDocumentWordExclusion(word);
        if (languageIndependentReason != null || !fragmentFilterEnabled) {
            return languageIndependentReason;
        }
        return fragmentFilter.findExclusion(word);
    }

    // Only the head rule is used: the other rules are for a single token (latin.short would drop a compound word of 2 letters).
    @Override
    public FragmentExclusion findCompoundWordExclusion(final String surface) {
        final FragmentExclusion exclusion = findDocumentWordExclusion(surface);
        return exclusion == FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD ? exclusion : null;
    }
}
