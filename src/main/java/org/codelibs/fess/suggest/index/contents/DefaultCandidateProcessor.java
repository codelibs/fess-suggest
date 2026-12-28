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
 * The candidate rules that do not depend on a language: only the words that are meaningless in any language are excluded. It is used
 * for the languages that have no rules of their own and for the search words, and the processors of the languages extend it.
 *
 * <p>The judgments that depend on the tokenizer are delegated to {@link KuromojiTokenizerRules}, because the analyzer of any language
 * can be Kuromoji.</p>
 */
class DefaultCandidateProcessor implements SuggestionCandidateProcessor {

    /** Whether the fragment filter is enabled. When it is disabled, no rule of the filter is applied, also in the subclasses. */
    protected final boolean fragmentFilterEnabled;

    private final KuromojiTokenizerRules tokenizerRules;

    DefaultCandidateProcessor(final CandidateOptions options, final KuromojiTokenizerRules tokenizerRules) {
        fragmentFilterEnabled = options.fragmentFilterEnabled();
        this.tokenizerRules = tokenizerRules;
    }

    @Override
    public FragmentExclusion findDocumentWordExclusion(final String word) {
        return fragmentFilterEnabled ? findLanguageIndependentExclusion(word) : null;
    }

    // There is no rule for the compound words that does not depend on a language.
    @Override
    public FragmentExclusion findCompoundWordExclusion(final String surface) {
        return null;
    }

    @Override
    public FragmentExclusion findSearchWordExclusion(final String word) {
        return fragmentFilterEnabled ? findLanguageIndependentExclusion(word) : null;
    }

    @Override
    public boolean isInflectedForm(final AnalyzeToken stageToken) {
        return tokenizerRules.isInflectedForm(stageToken);
    }

    @Override
    public List<CompoundWordExtractor> compoundWordExtractors() {
        return tokenizerRules.compoundWordExtractors();
    }

    // An empty word consists only of the small tsu and the long vowel marks (vacuous truth), so it is excluded.
    private static FragmentExclusion findLanguageIndependentExclusion(final String word) {
        if (AnalyzeTokens.isSokuonChouonOnly(word)) {
            return FragmentExclusion.SOKUON_CHOUON_ONLY;
        }
        if (AnalyzeTokens.hasNoLetterOrDigit(word)) {
            return FragmentExclusion.SYMBOL_ONLY;
        }
        return null;
    }
}
