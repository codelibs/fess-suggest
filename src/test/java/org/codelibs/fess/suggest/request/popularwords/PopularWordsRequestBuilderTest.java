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
package org.codelibs.fess.suggest.request.popularwords;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import org.codelibs.fess.suggest.Suggester;
import org.codelibs.fess.suggest.constants.SuggestConstants;
import org.codelibs.fess.suggest.entity.SuggestItem;
import org.codelibs.fess.suggest.SuggestTestServer;
import org.codelibs.opensearch.runner.OpenSearchRunner;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class PopularWordsRequestBuilderTest {
    static Suggester suggester;
    static OpenSearchRunner runner;
    static SuggestTestServer server;

    @BeforeClass
    public static void beforeClass() throws Exception {
        server = SuggestTestServer.start("PopularWordsRequestBuilderTest");
        runner = server.runner();
        runner.ensureYellow();
    }

    @AfterClass
    public static void afterClass() throws Exception {
        server.close();
    }

    @Before
    public void before() throws Exception {
        runner.admin().indices().prepareDelete("_all").execute().actionGet();
        runner.refresh();
        suggester = Suggester.builder().build(server.client(), "PopularWordsRequestBuilderTest");
        suggester.createIndexIfNothing();
    }

    @Test
    public void test_basicBuilder() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_setSize() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().setSize(5).execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addTag() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().addTag("tag1").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addRole() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().addRole(SuggestConstants.DEFAULT_ROLE).execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addField() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().addField("content").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addExcludeWord() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().addExcludeWord("test").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_setWindowSize() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().setWindowSize(50).execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_setQueryFreqThreshold() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords().setQueryFreqThreshold(5).execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_chainedBuilder() throws Exception {
        indexItems();

        PopularWordsResponse response = suggester.popularWords()
                .setSize(10)
                .addTag("tag1")
                .addRole(SuggestConstants.DEFAULT_ROLE)
                .addField("content")
                .setWindowSize(30)
                .setQueryFreqThreshold(5)
                .execute()
                .getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addTag_matchesAnyTag() throws Exception {
        indexTaggedItems();

        assertPopularWords(Set.of("クエリa", "クエリb", "クエリd"), builder -> builder.addTag("labelA"));
        assertPopularWords(Set.of("クエリa", "クエリb", "クエリc", "クエリd"), builder -> builder.addTag("labelA").addTag("labelZ"));
    }

    @Test
    public void test_addRequiredTag_withTags() throws Exception {
        indexTaggedItems();

        assertPopularWords(Set.of("クエリa"), builder -> builder.addTag("labelA").addRequiredTag("host1"));
        assertPopularWords(Set.of("クエリa", "クエリc"), builder -> builder.addTag("labelA").addTag("labelZ").addRequiredTag("host1"));
    }

    @Test
    public void test_addRequiredTag_withoutTags() throws Exception {
        indexTaggedItems();

        assertPopularWords(Set.of("クエリa", "クエリc"), builder -> builder.addRequiredTag("host1"));
        assertPopularWords(Set.of(), builder -> builder.addRequiredTag("host3"));
    }

    @Test
    public void test_addRequiredTag_multiple() throws Exception {
        indexTaggedItems();

        assertPopularWords(Set.of("クエリc"), builder -> builder.addRequiredTag("host1").addRequiredTag("labelZ"));
    }

    @Test
    public void test_addRequiredTag_ignoresBlank() throws Exception {
        indexTaggedItems();

        assertPopularWords(Set.of("クエリa", "クエリb", "クエリc", "クエリd"),
                builder -> builder.addRequiredTag(null).addRequiredTag("").addRequiredTag("  "));
    }

    private void assertPopularWords(final Set<String> expected, final Consumer<PopularWordsRequestBuilder> conditions) {
        final PopularWordsRequestBuilder builder = suggester.popularWords();
        conditions.accept(builder);

        final PopularWordsResponse response = builder.execute().getResponse();

        assertEquals(new TreeSet<>(expected), new TreeSet<>(response.getWords()));
    }

    private void indexTaggedItems() throws Exception {
        final String[][] tags = { { "host1", "labelA" }, { "host2", "labelA" }, { "host1", "labelZ" }, { "labelA" } };
        final String[] suffixes = { "a", "b", "c", "d" };
        final SuggestItem[] items = new SuggestItem[tags.length];
        for (int i = 0; i < items.length; i++) {
            final String[][] readings = { { "query" + suffixes[i] } };
            items[i] = new SuggestItem(new String[] { "クエリ" + suffixes[i] }, readings, new String[] { "content" }, 0, 15, -1, tags[i],
                    new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.QUERY);
        }
        suggester.indexer().index(items);
        suggester.refresh();
    }

    private void indexItems() throws Exception {
        SuggestItem[] items = new SuggestItem[3];
        for (int i = 0; i < 3; i++) {
            String[][] readings = new String[1][];
            readings[0] = new String[] { "query" + i };
            items[i] = new SuggestItem(new String[] { "クエリ" + i }, readings, new String[] { "content" }, 0, 15 + i, -1,
                    new String[] { "tag1" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.QUERY);
        }
        suggester.indexer().index(items);
        suggester.refresh();
    }
}
