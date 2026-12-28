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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.Set;

import org.junit.Test;

public class CandidateProcessorSelectorTest {

    private final CandidateProcessorSelector selector =
            new CandidateProcessorSelector(new CandidateOptions(true, false, false, true, true, 5, 20, Set.of(), Set.of()));

    @Test
    public void test_select_japaneseForJaAndUnspecified() {
        for (final String lang : new String[] { "ja", null, "" }) {
            assertEquals(lang, JapaneseCandidateProcessor.class, selector.select(lang).getClass());
        }
    }

    @Test
    public void test_select_englishForEn() {
        assertEquals(EnglishCandidateProcessor.class, selector.select("en").getClass());
    }

    @Test
    public void test_select_defaultForTheOthers() {
        // The language is compared exactly: a different case, a region and white spaces make another language.
        for (final String lang : new String[] { "ko", "zh-cn", "xx", "JA", "EN", "ja_JP", " ", " ja", "en " }) {
            assertEquals(lang, DefaultCandidateProcessor.class, selector.select(lang).getClass());
        }
    }

    @Test
    public void test_searchWordProcessor_isTheDefaultOne() {
        assertEquals(DefaultCandidateProcessor.class, selector.searchWordProcessor().getClass());
    }

    @Test
    public void test_processorsAreShared() {
        assertSame(selector.select("ja"), selector.select(null));
        assertSame(selector.select("ko"), selector.select("xx"));
        assertSame(selector.select("ko"), selector.searchWordProcessor());
    }
}
