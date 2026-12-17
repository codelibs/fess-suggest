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

public class SuggestRequestBuilderTest {
    static Suggester suggester;
    static OpenSearchRunner runner;
    static SuggestTestServer server;

    @BeforeClass
    public static void beforeClass() throws Exception {
        server = SuggestTestServer.start("SuggestRequestBuilderTest");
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
        suggester = Suggester.builder().build(server.client(), "SuggestRequestBuilderTest");
        suggester.createIndexIfNothing();
    }

    @Test
    public void test_basicBuilder() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setQuery("test").execute().getResponse();

        assertNotNull(response);
        assertEquals(1, response.getNum());
    }

    @Test
    public void test_setIndex() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setIndex(suggester.getIndex()).setQuery("test").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_setSize() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setSize(5).execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_setQuery() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setQuery("test").execute().getResponse();

        assertNotNull(response);
        assertEquals(1, response.getNum());
    }

    @Test
    public void test_addTag() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setQuery("test").addTag("tag1").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addRole() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setQuery("test").addRole(SuggestConstants.DEFAULT_ROLE).execute().getResponse();

        assertNotNull(response);
        assertEquals(1, response.getNum());
    }

    @Test
    public void test_addField() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setQuery("test").addField("content").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addKind() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().addKind("document").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addLang() throws Exception {
        SuggestItem[] items = new SuggestItem[1];
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        items[0] = new SuggestItem(new String[] { "test" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, new String[] { "en" }, SuggestItem.Kind.DOCUMENT);

        suggester.indexer().index(items);
        suggester.refresh();

        SuggestResponse response = suggester.suggest().setQuery("test").addLang("en").execute().getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_setSuggestDetail() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest().setQuery("test").setSuggestDetail(true).execute().getResponse();

        assertNotNull(response);
        if (response.getNum() > 0) {
            assertNotNull(response.getItems());
        }
    }

    @Test
    public void test_chainedBuilder() throws Exception {
        indexItems();

        SuggestResponse response = suggester.suggest()
                .setQuery("test")
                .setSize(10)
                .addTag("tag1")
                .addRole(SuggestConstants.DEFAULT_ROLE)
                .addField("content")
                .setSuggestDetail(true)
                .execute()
                .getResponse();

        assertNotNull(response);
    }

    @Test
    public void test_addTag_matchesAnyTag() throws Exception {
        indexTaggedItems();

        assertSuggestWords(Set.of("テスト a", "テスト b", "テスト d"), builder -> builder.addTag("labelA"));
        assertSuggestWords(Set.of("テスト a", "テスト b", "テスト c", "テスト d"), builder -> builder.addTag("labelA").addTag("labelZ"));
    }

    @Test
    public void test_addRequiredTag_withTags() throws Exception {
        indexTaggedItems();

        assertSuggestWords(Set.of("テスト a"), builder -> builder.addTag("labelA").addRequiredTag("host1"));
        assertSuggestWords(Set.of("テスト a", "テスト c"), builder -> builder.addTag("labelA").addTag("labelZ").addRequiredTag("host1"));
    }

    @Test
    public void test_addRequiredTag_withoutTags() throws Exception {
        indexTaggedItems();

        assertSuggestWords(Set.of("テスト a", "テスト c"), builder -> builder.addRequiredTag("host1"));
        assertSuggestWords(Set.of(), builder -> builder.addRequiredTag("host3"));
    }

    @Test
    public void test_addRequiredTag_multiple() throws Exception {
        indexTaggedItems();

        assertSuggestWords(Set.of("テスト c"), builder -> builder.addRequiredTag("host1").addRequiredTag("labelZ"));
    }

    @Test
    public void test_addRequiredTag_ignoresBlank() throws Exception {
        indexTaggedItems();

        assertSuggestWords(Set.of("テスト a", "テスト b", "テスト c", "テスト d"),
                builder -> builder.addRequiredTag(null).addRequiredTag("").addRequiredTag("  "));
    }

    /**
     * Asserts the suggested words for no query, a prefix query, a query with a trailing space and a multi word query.
     */
    private void assertSuggestWords(final Set<String> expected, final Consumer<SuggestRequestBuilder> conditions) {
        for (final String query : new String[] { "", "tes", "test ", "test wor" }) {
            final SuggestRequestBuilder builder = suggester.suggest().setQuery(query);
            conditions.accept(builder);

            final SuggestResponse response = builder.execute().getResponse();

            assertEquals("query=[" + query + "]", new TreeSet<>(expected), new TreeSet<>(response.getWords()));
        }
    }

    private void indexTaggedItems() throws Exception {
        final String[][] tags = { { "host1", "labelA" }, { "host2", "labelA" }, { "host1", "labelZ" }, { "labelA" } };
        final String[] suffixes = { "a", "b", "c", "d" };
        final SuggestItem[] items = new SuggestItem[tags.length];
        for (int i = 0; i < items.length; i++) {
            final String[][] readings = { { "test" }, { "word" + suffixes[i] } };
            items[i] = new SuggestItem(new String[] { "テスト", suffixes[i] }, readings, new String[] { "content" }, 1, 0, -1, tags[i],
                    new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        }
        suggester.indexer().index(items);
        suggester.refresh();
    }

    private void indexItems() throws Exception {
        SuggestItem[] items = new SuggestItem[1];
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        items[0] = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        suggester.indexer().index(items);
        suggester.refresh();
    }
}
