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

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The settings of the Japanese candidate rules, read from the system properties. See {@link DefaultContentsParser} for the properties.
 *
 * @param fragmentFilterEnabled Whether the fragment filter is enabled
 * @param latinShortEnabled Whether 2 ASCII letters or digits are excluded
 * @param singleHanEnabled Whether a single han character is excluded
 * @param inflectionEnabled Whether the inflected adjectives are excluded
 * @param compoundEnabled Whether the compound words are generated
 * @param compoundMaxTokens The max number of tokens in a compound word
 * @param compoundMaxLength The max number of characters in a compound word
 * @param compoundBreakCodePoints The code points of the break characters
 * @param compoundBreakTokens The surfaces of the break tokens
 */
record JapaneseCandidateOptions(boolean fragmentFilterEnabled, boolean latinShortEnabled, boolean singleHanEnabled,
        boolean inflectionEnabled, boolean compoundEnabled, int compoundMaxTokens, int compoundMaxLength,
        Set<Integer> compoundBreakCodePoints, Set<String> compoundBreakTokens) {

    /** The brackets: ASCII ones and the full-width and Japanese ones. Used when the break chars property is not set. */
    private static final String DEFAULT_COMPOUND_BREAK_CHARS = "()[]{}<>（）［］｛｝＜＞〈〉《》「」『』【】〔〕";

    /** The plural suffix. Used when the break tokens property is not set. */
    private static final String DEFAULT_COMPOUND_BREAK_TOKENS = "ら";

    private static final int DEFAULT_COMPOUND_MAX_TOKENS = 5;

    /** A compound word consists of at least 2 tokens, so a smaller max would disable the feature without saying so. */
    private static final int MIN_COMPOUND_MAX_TOKENS = 2;

    private static final int DEFAULT_COMPOUND_MAX_LENGTH = 20;

    /** Same as the max of the content_length_filter of the contents analyzers. */
    private static final int COMPOUND_MAX_LENGTH_LIMIT = 30;

    /**
     * Reads the settings from the system properties. An invalid number falls back to the default.
     * @return The settings
     */
    static JapaneseCandidateOptions fromSystemProperties() {
        final boolean fragmentFilterEnabled = Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.filter.enabled", "true"));
        // The optional rules extend the filter, so they are meaningless without it.
        final boolean latinShortEnabled =
                fragmentFilterEnabled && Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.latin.short.enabled"));
        final boolean singleHanEnabled =
                fragmentFilterEnabled && Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.single.han.enabled"));
        // The default is provisional until it is evaluated in the real environment.
        final boolean inflectionEnabled = Boolean.parseBoolean(System.getProperty("fess.suggest.fragment.inflection.enabled", "true"));
        final boolean compoundEnabled = Boolean.parseBoolean(System.getProperty("fess.suggest.compound.enabled", "true"));
        final int compoundMaxTokens = atLeastOrDefault(Integer.getInteger("fess.suggest.compound.max.tokens", DEFAULT_COMPOUND_MAX_TOKENS),
                MIN_COMPOUND_MAX_TOKENS, DEFAULT_COMPOUND_MAX_TOKENS);
        final int compoundMaxLength =
                Math.min(atLeastOrDefault(Integer.getInteger("fess.suggest.compound.max.length", DEFAULT_COMPOUND_MAX_LENGTH), 1,
                        DEFAULT_COMPOUND_MAX_LENGTH), COMPOUND_MAX_LENGTH_LIMIT);
        final Set<Integer> compoundBreakCodePoints = System.getProperty("fess.suggest.compound.break.chars", DEFAULT_COMPOUND_BREAK_CHARS)
                .codePoints()
                .boxed()
                .collect(Collectors.toUnmodifiableSet());
        final Set<String> compoundBreakTokens =
                parseBreakTokens(System.getProperty("fess.suggest.compound.break.tokens", DEFAULT_COMPOUND_BREAK_TOKENS));
        return new JapaneseCandidateOptions(fragmentFilterEnabled, latinShortEnabled, singleHanEnabled, inflectionEnabled, compoundEnabled,
                compoundMaxTokens, compoundMaxLength, compoundBreakCodePoints, compoundBreakTokens);
    }

    private static Set<String> parseBreakTokens(final String value) {
        return Arrays.stream(value.split(","))
                .map(String::strip)
                .filter(surface -> !surface.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static int atLeastOrDefault(final int value, final int min, final int defaultValue) {
        return value >= min ? value : defaultValue;
    }
}
