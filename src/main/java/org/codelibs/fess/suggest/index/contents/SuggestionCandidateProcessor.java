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
import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * The rules of the candidates that depend on a language or a tokenizer, seen from {@link DefaultContentsParser}. The parser does the
 * analysis requests, the counting and the logging, so an implementation only judges what it is given and has no mutable state.
 *
 * <p>An implementation is the rules of one language, or the ones independent of the language, selected by {@link
 * CandidateProcessorSelector}. The judgments that depend on the
 * attributes of the tokenizer do not differ by the language, so that they work whatever analyzer is used for the document.</p>
 */
interface SuggestionCandidateProcessor {

    /**
     * Finds the reason why a fragment (a token) of a document is not made a candidate.
     * @param word The word, not blank
     * @return The reason, or null if the word is kept
     */
    FragmentExclusion findDocumentWordExclusion(String word);

    /**
     * Finds the reason why a compound word of a document is not made a candidate.
     * @param surface The surface of the compound word
     * @return The reason, or null if the compound word is kept
     */
    FragmentExclusion findCompoundWordExclusion(String surface);

    /**
     * Finds the reason why a search word (of the search words and the query logs) is not made a candidate.
     * The parser uses only {@link CandidateProcessorSelector#searchWordProcessor()} for it, whatever the language is.
     * @param word The search word
     * @return The reason, or null if the word is kept
     */
    FragmentExclusion findSearchWordExclusion(String word);

    /**
     * Returns true if the token of the tokenizer stage is an inflected form that is not to be made a candidate.
     * @param stageToken The token of the tokenizer stage
     * @return True if the token is an inflected form
     */
    boolean isInflectedForm(AnalyzeToken stageToken);

    /**
     * Returns the extractors of the compound words. The parser applies them in this order, and a failure of one keeps the words of
     * the others.
     * @return The extractors
     */
    List<CompoundWordExtractor> compoundWordExtractors();

    /** Extracts compound words from the tokens of the tokenizer stage. */
    interface CompoundWordExtractor {

        /**
         * @param tokens The tokens of the tokenizer stage
         * @param charFilteredText The text after the char filters
         * @param degradations The causes why a run of tokens is not used are added to this set
         * @return The compound words
         */
        List<CompoundWord> extract(List<AnalyzeToken> tokens, String charFilteredText, Set<CompoundDegradation> degradations);
    }

    /**
     * A compound word.
     *
     * @param surface The lower-cased surface
     * @param reading The joined readings of the tokens
     */
    record CompoundWord(String surface, String reading) {
    }
}
