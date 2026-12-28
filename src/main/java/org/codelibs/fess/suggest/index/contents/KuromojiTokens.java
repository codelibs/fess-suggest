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

import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.codelibs.core.lang.StringUtil;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;

/**
 * Reads the attributes that Kuromoji gives to the tokens of the tokenizer stage. The language of the document is not used.
 */
final class KuromojiTokens {

    private static final String PART_OF_SPEECH_ATTRIBUTE = "partOfSpeech";

    private static final String READING_ATTRIBUTE = "reading";

    private static final String INFLECTION_FORM_ATTRIBUTE = "inflectionForm";

    /** The part of speech of the adjectives that have the inflected forms that are not words (なかっ, 大き, 難し). */
    private static final String INDEPENDENT_ADJECTIVE = "形容詞-自立";

    /** The inflection form of the dictionary form, which is a word (大きい). */
    private static final String BASIC_FORM = "基本形";

    /** Exact match with the part of speech given by the tokenizer. Includes the adjectival-noun stems (名詞-形容動詞語幹, e.g. 健康 in 健康診断). Numbers, counters and non-nouns are not included. */
    private static final Set<String> COMPOUND_PARTS_OF_SPEECH = Set.of("名詞-一般", "名詞-サ変接続", "名詞-固有名詞-一般", "名詞-固有名詞-人名-一般", "名詞-固有名詞-人名-姓",
            "名詞-固有名詞-人名-名", "名詞-固有名詞-組織", "名詞-固有名詞-地域-一般", "名詞-固有名詞-地域-国", "名詞-接尾-一般", "名詞-接尾-サ変接続", "名詞-接尾-地域", "名詞-形容動詞語幹");

    /** The part of speech of the numbers, both of digits and of kanji numerals. */
    private static final String NUMBER = "名詞-数";

    private KuromojiTokens() {
    }

    /**
     * Returns true if the token is a {@code 形容詞-自立} that is not the basic form. A token without the inflection form is not
     * judged as inflected, so that nothing is excluded when the tokenizer does not give the attribute.
     * @param token The token of the tokenizer stage
     * @return True if the token is an inflected adjective
     */
    static boolean isInflectedAdjective(final AnalyzeToken token) {
        final Map<String, Object> attributes = token.getAttributes();
        if (attributes == null) {
            return false;
        }
        final Object partOfSpeech = attributes.get(PART_OF_SPEECH_ATTRIBUTE);
        final Object inflectionForm = attributes.get(INFLECTION_FORM_ATTRIBUTE);
        return INDEPENDENT_ADJECTIVE.equals(partOfSpeech) && inflectionForm instanceof String && !((String) inflectionForm).isEmpty()
                && !BASIC_FORM.equals(inflectionForm);
    }

    /** The part of speech of the token, or an empty string if the tokenizer gives none. */
    static String partOfSpeechOf(final AnalyzeToken token) {
        final Map<String, Object> attributes = token.getAttributes();
        final Object partOfSpeech = attributes == null ? null : attributes.get(PART_OF_SPEECH_ATTRIBUTE);
        return partOfSpeech instanceof String ? (String) partOfSpeech : StringUtil.EMPTY;
    }

    /** True if the token is a noun that can be a part of a compound word. */
    static boolean isCompoundTarget(final AnalyzeToken token) {
        return COMPOUND_PARTS_OF_SPEECH.contains(partOfSpeechOf(token));
    }

    /** True if the token is a number, of digits or of kanji numerals. */
    static boolean isNumber(final AnalyzeToken token) {
        return NUMBER.equals(partOfSpeechOf(token));
    }

    // Full-width digits are already converted to ASCII by the char filter. Kanji numerals are not included.
    static boolean isAsciiNumber(final AnalyzeToken token) {
        return isNumber(token) && token.getTerm().chars().allMatch(c -> c >= '0' && c <= '9');
    }

    /**
     * The reading of the token (katakana), or its lower-cased surface if the tokenizer gives no reading. The surface is used instead
     * of leaving the reading to the reading converter, which would send analysis requests for every occurrence of the word, although
     * the tokenizer has already found no reading for it.
     */
    static String readingOrLowerCaseSurfaceOf(final AnalyzeToken token) {
        final Object reading = token.getAttributes() == null ? null : token.getAttributes().get(READING_ATTRIBUTE);
        if (reading instanceof String && !((String) reading).isEmpty()) {
            return (String) reading;
        }
        return token.getTerm().toLowerCase(Locale.ROOT);
    }
}
