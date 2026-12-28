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

/**
 * Selects the candidate processor by the language of a document. The language decides only the rules that depend on a language. The
 * judgments that depend on the tokenizer are the same in every processor and are made from the attributes of the tokens, so the name
 * of the analyzer is not used and no additional analysis request is needed.
 *
 * <p>The processors have no mutable state, so one instance of each is shared.</p>
 */
class CandidateProcessorSelector {

    private final SuggestionCandidateProcessor defaultProcessor;

    private final SuggestionCandidateProcessor japaneseProcessor;

    private final SuggestionCandidateProcessor englishProcessor;

    CandidateProcessorSelector(final CandidateOptions options) {
        final KuromojiTokenizerRules tokenizerRules = new KuromojiTokenizerRules(options);
        defaultProcessor = new DefaultCandidateProcessor(options, tokenizerRules);
        japaneseProcessor = new JapaneseCandidateProcessor(options, tokenizerRules);
        englishProcessor = new EnglishCandidateProcessor(options, tokenizerRules);
    }

    /**
     * Returns the processor of a document. A document without the language is treated as Japanese, because the default contents
     * analyzer is Kuromoji.
     * @param lang The language of the document, or null
     * @return The processor
     */
    SuggestionCandidateProcessor select(final String lang) {
        if (lang == null || lang.isEmpty() || "ja".equals(lang)) {
            return japaneseProcessor;
        }
        if ("en".equals(lang)) {
            return englishProcessor;
        }
        return defaultProcessor;
    }

    /**
     * Returns the processor of the search words, which are excluded only by the rules that do not depend on a language.
     * @return The processor
     */
    SuggestionCandidateProcessor searchWordProcessor() {
        return defaultProcessor;
    }
}
