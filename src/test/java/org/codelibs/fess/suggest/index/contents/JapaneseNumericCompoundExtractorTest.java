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

import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.COUNTER;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.NOUN;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.NUMBER;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.SUFFIX;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.SYMBOL;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.surfacesOf;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.t;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.textOf;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.tokens;
import static org.junit.Assert.assertEquals;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.CompoundDegradation;
import org.codelibs.fesen.opensearch.action.admin.indices.analyze.AnalyzeAction.AnalyzeToken;
import org.junit.Test;

public class JapaneseNumericCompoundExtractorTest {

    private final JapaneseNumericCompoundExtractor extractor =
            new JapaneseNumericCompoundExtractor(new CompoundRunJoiner(5, 20, Set.of(), Set.of(), token -> false, AnalyzeToken::getTerm));

    private List<String> extract(final String[]... termsAndPartsOfSpeech) {
        final List<AnalyzeToken> tokens = tokens(termsAndPartsOfSpeech);
        final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);
        return surfacesOf(extractor.extract(tokens, textOf(tokens), degradations));
    }

    @Test
    public void test_year() {
        assertEquals(List.of("2026年度予算"), extract(t("2026", NUMBER), t("年度", SUFFIX), t("予算", NOUN)));
    }

    @Test
    public void test_modelNumber() {
        assertEquals(List.of("iphone17"), extract(t("iPhone", NOUN), t("17", NUMBER), t("用", SUFFIX)));
    }

    @Test
    public void test_currency() {
        // Without the currency rules, these would be 3000プラン and 価格3000ユーロ.
        assertEquals(List.of(), extract(t("¥", SYMBOL), t("3000", NUMBER), t("プラン", NOUN)));
        assertEquals(List.of(), extract(t("価格", NOUN), t("3000", NUMBER), t("ユーロ", NOUN)));
    }

    @Test
    public void test_counter() {
        assertEquals(List.of(), extract(t("会員", NOUN), t("3", NUMBER), t("人", COUNTER)));
    }

    @Test
    public void test_date_isUsedUpToTheYear() {
        assertEquals(List.of("2026年"), extract(t("2026", NUMBER), t("年", SUFFIX), t("12", NUMBER), t("月", NOUN), t("予定", NOUN)));
    }

    @Test
    public void test_range() {
        assertEquals(List.of(), extract(t("予算", NOUN), t("3000", NUMBER), t("〜", SYMBOL), t("5000", NUMBER)));
    }

    @Test
    public void test_wordsWithoutNumber_areNotExtracted() {
        assertEquals(List.of(), extract(t("新型", NOUN), t("感染", NOUN)));
    }
}
