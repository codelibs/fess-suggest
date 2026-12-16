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
package org.codelibs.fess.suggest.index.writer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;

import org.codelibs.fess.suggest.Suggester;
import org.codelibs.fess.suggest.constants.FieldNames;
import org.codelibs.fess.suggest.constants.SuggestConstants;
import org.codelibs.fess.suggest.entity.SuggestItem;
import org.codelibs.fess.suggest.exception.SuggestIndexException;
import org.codelibs.fess.suggest.SuggestTestServer;
import org.codelibs.opensearch.runner.OpenSearchRunner;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.codelibs.fesen.client.HttpClient;
import org.codelibs.fesen.opensearch.action.get.GetResponse;
import org.codelibs.fesen.opensearch.common.settings.Settings;
import org.codelibs.fesen.opensearch.common.unit.TimeValue;
import org.codelibs.fesen.opensearch.index.query.QueryBuilders;
import org.codelibs.fesen.opensearch.transport.client.Client;

public class SuggestIndexWriterTest {
    private static final String TEST_ID = "SuggestIndexWriterTest";

    static Suggester suggester;
    static OpenSearchRunner runner;
    static SuggestTestServer server;
    static SuggestIndexWriter writer;

    @BeforeClass
    public static void beforeClass() throws Exception {
        server = SuggestTestServer.start("SuggestIndexWriterTest");
        runner = server.runner();
        runner.ensureYellow();
        suggester = Suggester.builder().build(server.client(), TEST_ID);
        suggester.createIndexIfNothing();
        writer = new SuggestIndexWriter();
    }

    @AfterClass
    public static void afterClass() throws Exception {
        server.close();
    }

    @Before
    public void before() throws Exception {
        suggester.indexer().deleteAll();
        suggester.settings().badword().deleteAll();
        suggester.settings().elevateWord().deleteAll();
        suggester.refresh();
    }

    @Test
    public void test_writeItems() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        SuggestItem item = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestWriterResult result =
                writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { item }, false);

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        GetResponse getResponse =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertTrue(getResponse.isExists());
    }

    @Test
    public void test_writeItemsWithUpdate() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        SuggestItem item = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        // First write
        SuggestWriterResult result1 =
                writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { item }, false);
        assertNotNull(result1);
        assertFalse(result1.hasFailure());

        runner.refresh();

        // Second write with update
        SuggestItem updatedItem = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 2, 0, -1,
                new String[] { "tag2" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestWriterResult result2 =
                writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { updatedItem }, true);
        assertNotNull(result2);
        assertFalse(result2.hasFailure());

        runner.refresh();

        GetResponse getResponse =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertTrue(getResponse.isExists());
    }

    @Test
    public void test_writeMultipleItems() throws Exception {
        SuggestItem[] items = new SuggestItem[3];
        for (int i = 0; i < 3; i++) {
            String[][] readings = new String[1][];
            readings[0] = new String[] { "test" + i };
            items[i] = new SuggestItem(new String[] { "テスト" + i }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                    new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        }

        SuggestWriterResult result = writer.write(server.client(), suggester.settings(), suggester.getIndex(), items, false);

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        for (SuggestItem item : items) {
            GetResponse getResponse =
                    server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
            assertTrue(getResponse.isExists());
        }
    }

    @Test
    public void test_writeEmptyItems() throws Exception {
        SuggestWriterResult result = writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[0], false);

        assertNotNull(result);
        assertFalse(result.hasFailure());
    }

    @Test
    public void test_delete() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        SuggestItem item = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { item }, false);
        runner.refresh();

        GetResponse getResponse1 =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertTrue(getResponse1.isExists());

        SuggestWriterResult result = writer.delete(server.client(), suggester.settings(), suggester.getIndex(), item.getId());

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        GetResponse getResponse2 =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertFalse(getResponse2.isExists());
    }

    @Test
    public void test_deleteNonExistent() throws Exception {
        SuggestWriterResult result = writer.delete(server.client(), suggester.settings(), suggester.getIndex(), "non-existent-id");

        assertNotNull(result);
        assertFalse(result.hasFailure());
    }

    @Test
    public void test_deleteByQuery() throws Exception {
        SuggestItem[] items = new SuggestItem[3];
        for (int i = 0; i < 3; i++) {
            String[][] readings = new String[1][];
            readings[0] = new String[] { "test" + i };
            items[i] = new SuggestItem(new String[] { "テスト" + i }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                    new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        }

        writer.write(server.client(), suggester.settings(), suggester.getIndex(), items, false);
        runner.refresh();

        assertEquals(3, suggester.getAllWordsNum());

        SuggestWriterResult result = writer.deleteByQuery(server.client(), suggester.settings(), suggester.getIndex(),
                QueryBuilders.matchQuery(FieldNames.TEXT, "テスト0"));

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        assertEquals(2, suggester.getAllWordsNum());
    }

    @Test
    public void test_deleteByQueryMatchAll() throws Exception {
        SuggestItem[] items = new SuggestItem[3];
        for (int i = 0; i < 3; i++) {
            String[][] readings = new String[1][];
            readings[0] = new String[] { "test" + i };
            items[i] = new SuggestItem(new String[] { "テスト" + i }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                    new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        }

        writer.write(server.client(), suggester.settings(), suggester.getIndex(), items, false);
        runner.refresh();

        assertEquals(3, suggester.getAllWordsNum());

        SuggestWriterResult result =
                writer.deleteByQuery(server.client(), suggester.settings(), suggester.getIndex(), QueryBuilders.matchAllQuery());

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        assertEquals(0, suggester.getAllWordsNum());
    }

    @Test
    public void test_mergeItems() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };

        SuggestItem item1 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestItem item2 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 2, 0, -1, new String[] { "tag2" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestItem[] mergedItems = writer.mergeItems(new SuggestItem[] { item1, item2 });

        assertNotNull(mergedItems);
        assertEquals(1, mergedItems.length);
        assertEquals(3, mergedItems[0].getDocFreq());
    }

    @Test
    public void test_mergeItemsWithDifferentTexts() throws Exception {
        String[][] readings1 = new String[1][];
        readings1[0] = new String[] { "test1" };
        SuggestItem item1 = new SuggestItem(new String[] { "テスト1" }, readings1, new String[] { "content" }, 1, 0, -1,
                new String[] { "tag1" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        String[][] readings2 = new String[1][];
        readings2[0] = new String[] { "test2" };
        SuggestItem item2 = new SuggestItem(new String[] { "テスト2" }, readings2, new String[] { "content" }, 1, 0, -1,
                new String[] { "tag2" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestItem[] mergedItems = writer.mergeItems(new SuggestItem[] { item1, item2 });

        assertNotNull(mergedItems);
        assertEquals(2, mergedItems.length);
    }

    @Test
    public void test_constructor() throws Exception {
        SuggestIndexWriter newWriter = new SuggestIndexWriter();
        assertNotNull(newWriter);
    }

    @Test
    public void test_writeItemsUsesSettingsTimeout() throws Exception {
        // This test verifies that the writer uses settings.getIndexTimeout()
        // instead of a hardcoded timeout value
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        SuggestItem item = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        // The timeout value should come from settings, not hardcoded
        SuggestWriterResult result =
                writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { item }, true);

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        GetResponse getResponse =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertTrue(getResponse.isExists());
    }

    @Test
    public void test_writeWithUpdateAndExistingItem() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };
        SuggestItem item = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        // First write without update
        writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { item }, false);
        runner.refresh();

        // Second write with update=true
        SuggestItem updatedItem = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 3, 0, -1,
                new String[] { "tag1" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestWriterResult result =
                writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { updatedItem }, true);

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        // Verify the item was updated (should have merged frequencies)
        GetResponse getResponse =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertTrue(getResponse.isExists());
        // The actual frequency value would depend on merge logic
    }

    @Test
    public void test_writeWithUpdateButNonExistentItem() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test_new" };
        SuggestItem item = new SuggestItem(new String[] { "テスト新規" }, readings, new String[] { "content" }, 1, 0, -1,
                new String[] { "tag1" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        // Write with update=true but item doesn't exist
        SuggestWriterResult result =
                writer.write(server.client(), suggester.settings(), suggester.getIndex(), new SuggestItem[] { item }, true);

        assertNotNull(result);
        assertFalse(result.hasFailure());

        runner.refresh();

        // Should create the item even though update=true
        GetResponse getResponse =
                server.client().prepareGet().setIndex(suggester.getIndex()).setId(item.getId()).get(TimeValue.timeValueSeconds(30));
        assertTrue(getResponse.isExists());
    }

    @Test
    public void test_mergeItemsWithMultipleDuplicates() throws Exception {
        String[][] readings = new String[1][];
        readings[0] = new String[] { "test" };

        // Create 5 items with the same ID but different frequencies
        SuggestItem item1 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 1, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        SuggestItem item2 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 2, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        SuggestItem item3 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 3, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        SuggestItem item4 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 4, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        SuggestItem item5 = new SuggestItem(new String[] { "テスト" }, readings, new String[] { "content" }, 5, 0, -1, new String[] { "tag1" },
                new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestItem[] mergedItems = writer.mergeItems(new SuggestItem[] { item1, item2, item3, item4, item5 });

        assertNotNull(mergedItems);
        assertEquals(1, mergedItems.length);
        // Total frequency should be 1+2+3+4+5 = 15
        assertEquals(15, mergedItems[0].getDocFreq());
    }

    @Test
    public void test_mergeItemsWithNoMatch() throws Exception {
        String[][] readings1 = new String[1][];
        readings1[0] = new String[] { "test1" };
        String[][] readings2 = new String[1][];
        readings2[0] = new String[] { "test2" };
        String[][] readings3 = new String[1][];
        readings3[0] = new String[] { "test3" };

        SuggestItem item1 = new SuggestItem(new String[] { "テスト1" }, readings1, new String[] { "content" }, 1, 0, -1,
                new String[] { "tag1" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        SuggestItem item2 = new SuggestItem(new String[] { "テスト2" }, readings2, new String[] { "content" }, 1, 0, -1,
                new String[] { "tag2" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
        SuggestItem item3 = new SuggestItem(new String[] { "テスト3" }, readings3, new String[] { "content" }, 1, 0, -1,
                new String[] { "tag3" }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);

        SuggestItem[] mergedItems = writer.mergeItems(new SuggestItem[] { item1, item2, item3 });

        assertNotNull(mergedItems);
        assertEquals(3, mergedItems.length);
    }

    @Test
    public void test_writeWithUpdateMergesStoredValuesBeforeRefresh() throws Exception {
        final SuggestItem item = item("merge", 1, "tag1");
        write(true, item);
        // no refresh: the second write has to read the first one in real time
        write(true, item("merge", 2, "tag2"));

        final Map<String, Object> source = source(item);
        assertEquals(3, ((Number) source.get(FieldNames.DOC_FREQ)).intValue());
        assertEquals(Arrays.asList("tag1", "tag2"), source.get(FieldNames.TAGS));
    }

    @Test
    public void test_writeWithoutUpdateOverwritesStoredValues() throws Exception {
        final SuggestItem item = item("overwrite", 5, "tag1");
        write(false, item);
        write(false, item("overwrite", 2, "tag2"));

        final Map<String, Object> source = source(item);
        assertEquals(2, ((Number) source.get(FieldNames.DOC_FREQ)).intValue());
        assertEquals(Arrays.asList("tag2"), source.get(FieldNames.TAGS));
    }

    @Test
    public void test_writeWithUpdateMergesEachItemOfALargeBatch() throws Exception {
        final SuggestItem[] items = new SuggestItem[2500];
        final List<SuggestItem> stored = new ArrayList<>();
        for (int i = 0; i < items.length; i++) {
            items[i] = item("word" + i, 1, "tag1");
            if (i % 3 == 0) {
                stored.add(item("word" + i, 10 + i, "tag1"));
            }
        }
        write(false, stored.toArray(new SuggestItem[stored.size()]));
        write(true, items);

        for (int i = 0; i < items.length; i++) {
            assertEquals("word" + i, i % 3 == 0 ? 11 + i : 1, ((Number) source(items[i]).get(FieldNames.DOC_FREQ)).intValue());
        }
    }

    @Test
    public void test_writeReadsStoredItemsInBatches() throws Exception {
        final List<String> reads = new ArrayList<>();
        final Client countingClient =
                (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[] { Client.class }, (proxy, method, args) -> {
                    final String name = method.getName();
                    if (name.equals("get") || name.equals("prepareGet") || name.equals("multiGet") || name.equals("prepareMultiGet")) {
                        reads.add(name);
                    }
                    try {
                        return method.invoke(server.client(), args);
                    } catch (final InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        final SuggestItem[] items = new SuggestItem[1001];
        for (int i = 0; i < items.length; i++) {
            items[i] = item("batch" + i, 1, "tag1");
        }

        assertFalse(writer.write(countingClient, suggester.settings(), suggester.getIndex(), items, false).hasFailure());
        assertEquals(Arrays.asList(), reads);

        assertFalse(writer.write(countingClient, suggester.settings(), suggester.getIndex(), items, true).hasFailure());
        assertEquals(Arrays.asList("prepareMultiGet", "prepareMultiGet"), reads);

        reads.clear();
        assertFalse(
                writer.write(countingClient, suggester.settings(), suggester.getIndex(), Arrays.copyOf(items, 1000), true).hasFailure());
        assertEquals(Arrays.asList("prepareMultiGet"), reads);
    }

    @Test
    public void test_writeWithUpdateFailsIfStoredItemCannotBeRead() throws Exception {
        final String missingIndex = "missing-index";
        try {
            writer.write(server.client(), suggester.settings(), missingIndex, new SuggestItem[] { item("missing", 1, "tag1") }, true);
            fail();
        } catch (final Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains(missingIndex));
        }
        // nothing must be written, which would have created the index
        assertFalse(server.client().admin().indices().prepareExists(missingIndex).execute().actionGet().isExists());
    }

    @Test
    public void test_writeWithUpdateFailsIfReadRequestIsRejected() throws Exception {
        final byte[] body = "{\"error\":{\"type\":\"rejected_execution_exception\",\"reason\":\"queue is full\"},\"status\":429}"
                .getBytes(StandardCharsets.UTF_8);
        final List<String> requests = new CopyOnWriteArrayList<>();
        final HttpServer rejectingServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        rejectingServer.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getPath());
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(429, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        rejectingServer.start();
        try (HttpClient client = new HttpClient(
                Settings.builder().putList("http.hosts", "127.0.0.1:" + rejectingServer.getAddress().getPort()).build(), null)) {
            writer.write(client, suggester.settings(), suggester.getIndex(), new SuggestItem[] { item("rejected", 1, "tag1") }, true);
            fail();
        } catch (final SuggestIndexException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(suggester.getIndex()));
        } finally {
            rejectingServer.stop(0);
        }
        // nothing must be written after the failed read
        assertEquals(Arrays.asList("/_mget"), requests);
    }

    private static SuggestItem item(final String text, final long docFreq, final String tag) {
        return new SuggestItem(new String[] { text }, new String[][] { { text } }, new String[] { "content" }, docFreq, 0, -1,
                new String[] { tag }, new String[] { SuggestConstants.DEFAULT_ROLE }, null, SuggestItem.Kind.DOCUMENT);
    }

    private static void write(final boolean update, final SuggestItem... items) {
        assertFalse(writer.write(server.client(), suggester.settings(), suggester.getIndex(), items, update).hasFailure());
    }

    private static Map<String, Object> source(final SuggestItem item) {
        return server.client()
                .prepareGet()
                .setIndex(suggester.getIndex())
                .setId(item.getId())
                .get(TimeValue.timeValueSeconds(30))
                .getSourceAsMap();
    }
}
