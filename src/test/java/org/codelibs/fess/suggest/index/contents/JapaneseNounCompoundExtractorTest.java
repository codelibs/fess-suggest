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

import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.NOUN;
import static org.codelibs.fess.suggest.index.contents.CompoundTestTokens.NUMBER;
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

public class JapaneseNounCompoundExtractorTest {

    private final JapaneseNounCompoundExtractor extractor =
            new JapaneseNounCompoundExtractor(new CompoundRunJoiner(2, 20, Set.of(), Set.of(), token -> false, AnalyzeToken::getTerm));

    private final Set<CompoundDegradation> degradations = EnumSet.noneOf(CompoundDegradation.class);

    @Test
    public void test_extract_joinsTargetPartsOfSpeechOnly() {
        final List<AnalyzeToken> tokens =
                tokens(t("健康", "名詞-形容動詞語幹"), t("診断", "名詞-サ変接続"), t("の", "助詞-連体化"), t("東京", "名詞-固有名詞-地域-一般"), t("3", NUMBER));

        assertEquals(List.of("健康診断"), surfacesOf(extractor.extract(tokens, textOf(tokens), degradations)));
        assertEquals(Set.of(), degradations);
    }

    @Test
    public void test_extract_recordsDegradation() {
        final List<AnalyzeToken> tokens = tokens(t("新型", NOUN), t("感染", NOUN), t("対策", NOUN));

        assertEquals(List.of(), extractor.extract(tokens, textOf(tokens), degradations));
        assertEquals(Set.of(CompoundDegradation.OVER_LIMIT), degradations);
    }
}
