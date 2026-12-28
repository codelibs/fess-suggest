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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class JapaneseCandidateOptionsTest {

    private static final String PROP_FILTER = "fess.suggest.fragment.filter.enabled";

    private static final String PROP_LATIN_SHORT = "fess.suggest.fragment.latin.short.enabled";

    private static final String PROP_SINGLE_HAN = "fess.suggest.fragment.single.han.enabled";

    private static final String PROP_INFLECTION = "fess.suggest.fragment.inflection.enabled";

    private static final String PROP_COMPOUND = "fess.suggest.compound.enabled";

    private static final String PROP_MAX_TOKENS = "fess.suggest.compound.max.tokens";

    private static final String PROP_MAX_LENGTH = "fess.suggest.compound.max.length";

    private static final String PROP_BREAK_CHARS = "fess.suggest.compound.break.chars";

    private static final String PROP_BREAK_TOKENS = "fess.suggest.compound.break.tokens";

    private static final String[] PROPERTIES = { PROP_FILTER, PROP_LATIN_SHORT, PROP_SINGLE_HAN, PROP_INFLECTION, PROP_COMPOUND,
            PROP_MAX_TOKENS, PROP_MAX_LENGTH, PROP_BREAK_CHARS, PROP_BREAK_TOKENS };

    private final Map<String, String> originalProperties = new HashMap<>();

    @Before
    public void setUp() {
        for (final String name : PROPERTIES) {
            originalProperties.put(name, System.getProperty(name));
            System.clearProperty(name);
        }
    }

    @After
    public void tearDown() {
        originalProperties.forEach((name, value) -> {
            if (value == null) {
                System.clearProperty(name);
            } else {
                System.setProperty(name, value);
            }
        });
    }

    @Test
    public void test_defaults() {
        final JapaneseCandidateOptions options = JapaneseCandidateOptions.fromSystemProperties();

        assertTrue(options.fragmentFilterEnabled());
        assertFalse(options.latinShortEnabled());
        assertFalse(options.singleHanEnabled());
        assertTrue(options.inflectionEnabled());
        assertTrue(options.compoundEnabled());
        assertEquals(5, options.compoundMaxTokens());
        assertEquals(20, options.compoundMaxLength());
        assertEquals("()[]{}<>（）［］｛｝＜＞〈〉《》「」『』【】〔〕".codePoints().boxed().collect(Collectors.toSet()), options.compoundBreakCodePoints());
        assertEquals(Set.of("ら"), options.compoundBreakTokens());
    }

    @Test
    public void test_invalidNumbers_fallBackToDefaults() {
        System.setProperty(PROP_MAX_TOKENS, "1");
        System.setProperty(PROP_MAX_LENGTH, "0");

        final JapaneseCandidateOptions tooSmall = JapaneseCandidateOptions.fromSystemProperties();

        assertEquals(5, tooSmall.compoundMaxTokens());
        assertEquals(20, tooSmall.compoundMaxLength());

        System.setProperty(PROP_MAX_TOKENS, "abc");
        System.setProperty(PROP_MAX_LENGTH, "abc");

        final JapaneseCandidateOptions notNumber = JapaneseCandidateOptions.fromSystemProperties();

        assertEquals(5, notNumber.compoundMaxTokens());
        assertEquals(20, notNumber.compoundMaxLength());
    }

    @Test
    public void test_numbersInRange_areUsed() {
        System.setProperty(PROP_MAX_TOKENS, "2");
        System.setProperty(PROP_MAX_LENGTH, "1");

        final JapaneseCandidateOptions smallest = JapaneseCandidateOptions.fromSystemProperties();

        assertEquals(2, smallest.compoundMaxTokens());
        assertEquals(1, smallest.compoundMaxLength());

        System.setProperty(PROP_MAX_TOKENS, "8");
        System.setProperty(PROP_MAX_LENGTH, "25");

        final JapaneseCandidateOptions inRange = JapaneseCandidateOptions.fromSystemProperties();

        assertEquals(8, inRange.compoundMaxTokens());
        assertEquals(25, inRange.compoundMaxLength());
    }

    @Test
    public void test_inflectionAndCompound_canBeDisabled() {
        System.setProperty(PROP_INFLECTION, "false");
        System.setProperty(PROP_COMPOUND, "false");

        final JapaneseCandidateOptions options = JapaneseCandidateOptions.fromSystemProperties();

        assertFalse(options.inflectionEnabled());
        assertFalse(options.compoundEnabled());
    }

    @Test
    public void test_maxLength_isRoundedDownToLimit() {
        System.setProperty(PROP_MAX_LENGTH, "31");

        assertEquals(30, JapaneseCandidateOptions.fromSystemProperties().compoundMaxLength());
    }

    @Test
    public void test_breakTokens_areStrippedAndEmptyElementsIgnored() {
        System.setProperty(PROP_BREAK_TOKENS, " たち , ,等");

        assertEquals(Set.of("たち", "等"), JapaneseCandidateOptions.fromSystemProperties().compoundBreakTokens());
    }

    @Test
    public void test_emptyBreakProperties_meanNoBreak() {
        System.setProperty(PROP_BREAK_CHARS, "");
        System.setProperty(PROP_BREAK_TOKENS, "");

        final JapaneseCandidateOptions options = JapaneseCandidateOptions.fromSystemProperties();

        assertTrue(options.compoundBreakCodePoints().isEmpty());
        assertTrue(options.compoundBreakTokens().isEmpty());
    }

    @Test
    public void test_optionalFragmentRules_requireTheFilter() {
        System.setProperty(PROP_LATIN_SHORT, "true");
        System.setProperty(PROP_SINGLE_HAN, "true");

        final JapaneseCandidateOptions enabled = JapaneseCandidateOptions.fromSystemProperties();

        assertTrue(enabled.latinShortEnabled());
        assertTrue(enabled.singleHanEnabled());

        System.setProperty(PROP_FILTER, "false");

        final JapaneseCandidateOptions disabled = JapaneseCandidateOptions.fromSystemProperties();

        assertFalse(disabled.fragmentFilterEnabled());
        assertFalse(disabled.latinShortEnabled());
        assertFalse(disabled.singleHanEnabled());
    }
}
