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
package org.codelibs.fess.suggest.request.suggest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.codelibs.fess.suggest.constants.FieldNames;
import org.codelibs.fess.suggest.converter.ReadingConverter;
import org.codelibs.fess.suggest.exception.SuggesterException;
import org.codelibs.fess.suggest.normalizer.Normalizer;
import org.codelibs.fesen.opensearch.common.lucene.search.function.CombineFunction;
import org.codelibs.fesen.opensearch.common.lucene.search.function.FieldValueFactorFunction;
import org.codelibs.fesen.opensearch.common.lucene.search.function.FunctionScoreQuery;
import org.codelibs.fesen.opensearch.core.common.Strings;
import org.codelibs.fesen.opensearch.index.query.BoolQueryBuilder;
import org.codelibs.fesen.opensearch.index.query.QueryBuilder;
import org.codelibs.fesen.opensearch.index.query.QueryBuilders;
import org.codelibs.fesen.opensearch.index.query.functionscore.FieldValueFactorFunctionBuilder;
import org.codelibs.fesen.opensearch.index.query.functionscore.FunctionScoreQueryBuilder;
import org.codelibs.fesen.opensearch.index.query.functionscore.WeightBuilder;

/**
 * Builds OpenSearch queries for suggestion requests.
 *
 * <p>This class encapsulates the query building logic extracted from SuggestRequest,
 * including reading conversion, normalization, and function score query construction.</p>
 */
public class SuggestQueryBuilder {

    /** A romaji reading: ASCII lower-case letters only. */
    private static final Pattern ROMAJI_READING_PATTERN = Pattern.compile("[a-z]+");

    /** A single n before a consonant other than n and y (kenkou, shindan). */
    private static final Pattern SINGLE_N_BEFORE_CONSONANT_PATTERN = Pattern.compile("(?<!n)n(?=[b-df-hj-mp-tv-xz])");

    /** A single n at the end of a reading (shindan). */
    private static final Pattern SINGLE_N_AT_END_PATTERN = Pattern.compile("(?<!n)n$");

    /** A double n before a vowel, the syllabic n followed by the n row (annai, minna). */
    private static final Pattern DOUBLE_N_BEFORE_VOWEL_PATTERN = Pattern.compile("(?<!n)nn(?=[aiueo])");

    private final ReadingConverter readingConverter;
    private final Normalizer normalizer;
    private final List<String> languages;
    private final float prefixMatchWeight;

    /**
     * Constructs a new SuggestQueryBuilder.
     *
     * @param readingConverter The reading converter.
     * @param normalizer The normalizer.
     * @param languages The list of languages.
     * @param prefixMatchWeight The prefix match weight.
     */
    public SuggestQueryBuilder(final ReadingConverter readingConverter, final Normalizer normalizer, final List<String> languages,
            final float prefixMatchWeight) {
        this.readingConverter = readingConverter;
        this.normalizer = normalizer;
        this.languages = languages;
        this.prefixMatchWeight = prefixMatchWeight;
    }

    /**
     * Builds the query for suggestions.
     * @param q The query string.
     * @param fields The fields to search in.
     * @return The QueryBuilder instance.
     */
    public QueryBuilder buildQuery(final String q, final List<String> fields) {
        try {
            final QueryBuilder queryBuilder;
            if (Strings.isNullOrEmpty(q)) {
                queryBuilder = QueryBuilders.matchAllQuery();
            } else {
                final String fullWidthSpace = "\u3000";
                final boolean prefixQuery = !q.endsWith(" ") && !q.endsWith(fullWidthSpace);
                List<String> readingList = new ArrayList<>();

                final String[] langsArray = languages.toArray(new String[languages.size()]);

                final BoolQueryBuilder boolQueryBuilder = QueryBuilders.boolQuery();
                final String[] queries = q.replace(fullWidthSpace, " ").replaceAll(" +", " ").trim().split(" ");
                for (int i = 0; i < queries.length; i++) {
                    final String fieldName = FieldNames.READING_PREFIX + i;

                    final String query;
                    if (normalizer == null) {
                        query = queries[i];
                    } else {
                        query = normalizer.normalize(queries[i], "", langsArray);
                    }

                    if (readingConverter == null) {
                        readingList.add(query);
                    } else {
                        readingList = readingConverter.convert(query, "", langsArray);
                    }

                    final boolean prefix = i + 1 == queries.length && prefixQuery;
                    final List<String> readings = addDoubledNReadings(readingList, prefix);
                    final BoolQueryBuilder readingQueryBuilder = QueryBuilders.boolQuery().minimumShouldMatch(1);
                    final int readingNum = readings.size();
                    for (int readingCount = 0; readingCount < readingNum; readingCount++) {
                        final String reading = readings.get(readingCount);
                        if (prefix) {
                            readingQueryBuilder.should(QueryBuilders.prefixQuery(fieldName, reading));
                        } else {
                            readingQueryBuilder.should(QueryBuilders.termQuery(fieldName, reading));
                        }
                    }
                    readingList.clear();
                    boolQueryBuilder.must(readingQueryBuilder);
                }
                queryBuilder = boolQueryBuilder;
            }

            return queryBuilder;
        } catch (final IOException e) {
            throw new SuggesterException("Failed to create queryString.", e);
        }
    }

    /**
     * Adds the readings in which a single n of the romaji readings is written as nn. The romaji readings of the suggest index write
     * the syllabic n (ン) as nn ({@code 健康} is {@code kennkou}), so a query with a single n ({@code kenkou}, {@code shindan})
     * would not match them. One reading is added for each romaji reading that has a single n before a consonant other than n and y,
     * or, for a term query, at the end: a single n at the end of a prefix query already matches nn. For the same reason the syllabic
     * n before the n row is stored as nnn ({@code 案内} is {@code annnai}), so a double n before a vowel ({@code annai},
     * {@code minna}) is also written as nnn. A single n before a vowel or y is not changed, because it is ambiguous ({@code kani} is
     * not {@code kanni}). The given readings are kept as they are.
     * @param readingList The readings of a word of the query.
     * @param prefix True if the readings are used for a prefix query.
     * @return The readings with the added ones.
     */
    List<String> addDoubledNReadings(final List<String> readingList, final boolean prefix) {
        final List<String> readings = new ArrayList<>(readingList);
        for (final String reading : readingList) {
            if (reading == null || !ROMAJI_READING_PATTERN.matcher(reading).matches()) {
                continue;
            }
            String doubled = SINGLE_N_BEFORE_CONSONANT_PATTERN.matcher(reading).replaceAll("nn");
            if (!prefix) {
                doubled = SINGLE_N_AT_END_PATTERN.matcher(doubled).replaceAll("nn");
            }
            doubled = DOUBLE_N_BEFORE_VOWEL_PATTERN.matcher(doubled).replaceAll("nnn");
            if (!readings.contains(doubled)) {
                readings.add(doubled);
            }
        }
        return readings;
    }

    /**
     * Builds a filter query.
     * @param fieldName The field name.
     * @param words The words to filter by.
     * @return The QueryBuilder instance.
     */
    public QueryBuilder buildFilterQuery(final String fieldName, final List<String> words) {
        final BoolQueryBuilder boolQueryBuilder = QueryBuilders.boolQuery().minimumShouldMatch(1);
        words.stream().forEach(word -> boolQueryBuilder.should(QueryBuilders.termQuery(fieldName, word)));
        return boolQueryBuilder;
    }

    /**
     * Builds a function score query.
     * @param query The query string.
     * @param queryBuilder The query builder.
     * @return The QueryBuilder instance.
     */
    public QueryBuilder buildFunctionScoreQuery(final String query, final QueryBuilder queryBuilder) {

        final List<FunctionScoreQueryBuilder.FilterFunctionBuilder> flist = new ArrayList<>();

        if (isSingleWordQuery(query) && !isHiraganaQuery(query)) {
            flist.add(new FunctionScoreQueryBuilder.FilterFunctionBuilder(QueryBuilders.prefixQuery(FieldNames.TEXT, query),
                    new WeightBuilder().setWeight(prefixMatchWeight)));
        }

        flist.add(new FunctionScoreQueryBuilder.FilterFunctionBuilder(new FieldValueFactorFunctionBuilder(FieldNames.DOC_FREQ).missing(0.1f)
                .modifier(FieldValueFactorFunction.Modifier.LOG2P)
                .setWeight(1.0F)));
        flist.add(
                new FunctionScoreQueryBuilder.FilterFunctionBuilder(new FieldValueFactorFunctionBuilder(FieldNames.QUERY_FREQ).missing(0.1f)
                        .modifier(FieldValueFactorFunction.Modifier.LOG2P)
                        .setWeight(1.0F)));
        flist.add(new FunctionScoreQueryBuilder.FilterFunctionBuilder(
                new FieldValueFactorFunctionBuilder(FieldNames.USER_BOOST).missing(1f).setWeight(1.0F)));
        final FunctionScoreQueryBuilder functionScoreQueryBuilder = QueryBuilders.functionScoreQuery(queryBuilder,
                flist.toArray(new FunctionScoreQueryBuilder.FilterFunctionBuilder[flist.size()]));

        functionScoreQueryBuilder.boostMode(CombineFunction.REPLACE);
        functionScoreQueryBuilder.scoreMode(FunctionScoreQuery.ScoreMode.MULTIPLY);

        return functionScoreQueryBuilder;
    }

    /**
     * Checks if the query is a single word query.
     * @param query The query string.
     * @return True if it is a single word query, false otherwise.
     */
    boolean isSingleWordQuery(final String query) {
        final String fullWidthSpace = "\u3000";
        return !Strings.isNullOrEmpty(query) && !query.contains(" ") && !query.contains(fullWidthSpace);
    }

    /**
     * Checks if the query is a hiragana query.
     * @param query The query string.
     * @return True if it is a hiragana query, false otherwise.
     */
    boolean isHiraganaQuery(final String query) {
        return query.matches("^[\\u3040-\\u309F]+$");
    }
}
