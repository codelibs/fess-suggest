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

import java.util.Arrays;

import org.codelibs.fess.suggest.entity.SuggestItem;
import org.codelibs.fess.suggest.exception.SuggestIndexException;
import org.codelibs.fess.suggest.settings.SuggestSettings;
import org.codelibs.fess.suggest.util.SuggestUtil;
import org.codelibs.fesen.opensearch.OpenSearchException;
import org.codelibs.fesen.opensearch.action.bulk.BulkItemResponse;
import org.codelibs.fesen.opensearch.action.bulk.BulkRequestBuilder;
import org.codelibs.fesen.opensearch.action.bulk.BulkResponse;
import org.codelibs.fesen.opensearch.action.get.GetResponse;
import org.codelibs.fesen.opensearch.action.get.MultiGetItemResponse;
import org.codelibs.fesen.opensearch.action.get.MultiGetRequest;
import org.codelibs.fesen.opensearch.action.get.MultiGetRequestBuilder;
import org.codelibs.fesen.opensearch.action.index.IndexAction;
import org.codelibs.fesen.opensearch.action.index.IndexRequest;
import org.codelibs.fesen.opensearch.action.index.IndexRequestBuilder;
import org.codelibs.fesen.opensearch.common.xcontent.XContentType;
import org.codelibs.fesen.opensearch.core.common.Strings;
import org.codelibs.fesen.opensearch.index.query.QueryBuilder;
import org.codelibs.fesen.opensearch.transport.client.Client;

/**
 * SuggestIndexWriter is an implementation of the SuggestWriter interface that provides methods to write, delete,
 * and delete by query suggest items in an OpenSearch index.
 */
public class SuggestIndexWriter implements SuggestWriter {
    /** The maximum number of stored items read by one multi-get request. */
    private static final int MULTI_GET_SIZE = 1000;

    /**
     * Constructs a new {@link SuggestIndexWriter}.
     */
    public SuggestIndexWriter() {
        // nothing
    }

    @Override
    public SuggestWriterResult write(final Client client, final SuggestSettings settings, final String index, final SuggestItem[] items,
            final boolean update) {
        final BulkRequestBuilder bulkRequestBuilder = client.prepareBulk();

        final SuggestItem[] mergedItems = mergeItems(items);
        if (mergedItems.length == 0) {
            return new SuggestWriterResult();
        }

        for (int start = 0; start < mergedItems.length; start += MULTI_GET_SIZE) {
            final SuggestItem[] chunk = Arrays.copyOfRange(mergedItems, start, Math.min(start + MULTI_GET_SIZE, mergedItems.length));
            // the stored items are needed only to merge them into the new ones
            final MultiGetItemResponse[] storedItems = update ? getStoredItems(client, settings, index, chunk) : null;
            for (int i = 0; i < chunk.length; i++) {
                final SuggestItem item = chunk[i];
                final GetResponse getResponse = storedItems != null ? storedItems[i].getResponse() : null;
                final IndexRequestBuilder indexRequestBuilder = new IndexRequestBuilder(client, IndexAction.INSTANCE, index);
                indexRequestBuilder.setId(item.getId())
                        .setOpType(IndexRequest.OpType.INDEX)
                        .setSource(getResponse != null && getResponse.isExists() ? item.getUpdatedSource(getResponse.getSourceAsMap())
                                : item.getSource());
                bulkRequestBuilder.add(indexRequestBuilder);
            }
        }

        final BulkResponse response = bulkRequestBuilder.execute().actionGet(settings.getBulkTimeout());
        final SuggestWriterResult result = new SuggestWriterResult();
        if (response.hasFailures()) {
            for (final BulkItemResponse bulkItemResponses : response.getItems()) {
                if (bulkItemResponses.isFailed()) {
                    result.addFailure(new SuggestIndexException("Bulk failure. " + bulkItemResponses.getFailureMessage()));
                }
            }
        }

        return result;
    }

    /**
     * Reads the stored versions of the given items with one multi-get request.
     *
     * @param client   the client used to interact with the search engine
     * @param settings the settings for the suggest feature
     * @param index    the name of the index to read from
     * @param items    the items to read
     * @return the responses, in the order of the items
     * @throws SuggestIndexException if any of the items cannot be read
     */
    private MultiGetItemResponse[] getStoredItems(final Client client, final SuggestSettings settings, final String index,
            final SuggestItem[] items) {
        final MultiGetRequestBuilder multiGetRequestBuilder = client.prepareMultiGet();
        for (final SuggestItem item : items) {
            multiGetRequestBuilder.add(new MultiGetRequest.Item(index, item.getId()));
        }

        final MultiGetItemResponse[] responses;
        try {
            responses = multiGetRequestBuilder.execute().actionGet(settings.getIndexTimeout()).getResponses();
        } catch (final OpenSearchException e) {
            throw new SuggestIndexException("Failed to read stored items from " + index + ": requested=" + items.length, e);
        }
        // fesen-httpclient 3.10 and earlier turn the rejection of a whole request into a response without items
        if (responses.length != items.length) {
            throw new SuggestIndexException(
                    "Failed to read stored items from " + index + ": requested=" + items.length + ", received=" + responses.length);
        }
        for (final MultiGetItemResponse response : responses) {
            // a failed read must not be taken for a missing item, or the stored values would be overwritten
            if (response.isFailed()) {
                throw new SuggestIndexException(
                        "Failed to read a stored item: " + Strings.toString(XContentType.JSON, response.getFailure()));
            }
        }
        return responses;
    }

    @Override
    public SuggestWriterResult delete(final Client client, final SuggestSettings settings, final String index, final String id) {
        final SuggestWriterResult result = new SuggestWriterResult();
        try {
            client.prepareDelete().setIndex(index).setId(id).execute().actionGet(settings.getIndexTimeout());
        } catch (final Exception e) {
            result.addFailure(e);
        }
        return result;
    }

    @Override
    public SuggestWriterResult deleteByQuery(final Client client, final SuggestSettings settings, final String index,
            final QueryBuilder queryBuilder) {
        final SuggestWriterResult result = new SuggestWriterResult();
        try {
            SuggestUtil.deleteByQuery(client, settings, index, queryBuilder);
        } catch (final Exception e) {
            result.addFailure(e);
        }
        return result;
    }

}
