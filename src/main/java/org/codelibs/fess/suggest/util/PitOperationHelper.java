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
package org.codelibs.fess.suggest.util;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.fess.suggest.exception.PitUnavailableException;
import org.codelibs.fess.suggest.settings.SuggestSettings;
import org.codelibs.fesen.opensearch.OpenSearchStatusException;
import org.codelibs.fesen.opensearch.action.search.CreatePitAction;
import org.codelibs.fesen.opensearch.action.search.CreatePitRequest;
import org.codelibs.fesen.opensearch.action.search.CreatePitResponse;
import org.codelibs.fesen.opensearch.action.search.SearchRequest;
import org.codelibs.fesen.opensearch.action.search.SearchRequestBuilder;
import org.codelibs.fesen.opensearch.action.search.SearchResponse;
import org.codelibs.fesen.opensearch.common.unit.TimeValue;
import org.codelibs.fesen.opensearch.core.rest.RestStatus;
import org.codelibs.fesen.opensearch.index.query.QueryBuilder;
import org.codelibs.fesen.opensearch.search.SearchHit;
import org.codelibs.fesen.opensearch.search.builder.PointInTimeBuilder;
import org.codelibs.fesen.opensearch.search.sort.SortBuilders;
import org.codelibs.fesen.opensearch.transport.client.Client;

/**
 * Helper class for Point in Time (PIT) based search operations in OpenSearch.
 * Centralizes the PIT and {@code search_after} logic to reduce code duplication across
 * settings and indexer classes.
 *
 * <p>This class provides methods to walk over every document matching a query with different
 * processing patterns:
 * <ul>
 * <li>{@link #search(Client, SuggestSettings, String, QueryBuilder, int, HitProcessor)} - Collects results into a list</li>
 * <li>{@link #searchWithCallback(Client, SuggestSettings, String, QueryBuilder, int, Consumer)} - Processes each hit individually</li>
 * <li>{@link #searchWithBatchCallback(Client, SuggestSettings, String, QueryBuilder, int, Consumer)} - Processes hits page by page</li>
 * </ul>
 *
 * <p>A PIT search must not carry the index names, the routing nor the preference on the search
 * request itself; they belong to the PIT creation request. {@link #createPit(Client, SuggestSettings, SearchRequest, String...)}
 * takes care of moving them, and the created context is always released in a {@code finally} block.
 */
public final class PitOperationHelper {
    private static final Logger logger = LogManager.getLogger(PitOperationHelper.class);

    /** The first interval, in milliseconds, between PIT based reads while the target index's primary shard has not started. */
    private static final long PIT_RETRY_INITIAL_INTERVAL = 100L;

    /** The longest interval, in milliseconds, between PIT based reads while the target index's primary shard has not started. */
    private static final long PIT_RETRY_MAX_INTERVAL = 2000L;

    private PitOperationHelper() {
        // Utility class
    }

    /**
     * Functional interface for processing search hits during PIT operations.
     *
     * @param <T> The type of item to accumulate
     */
    @FunctionalInterface
    public interface HitProcessor<T> {
        /**
         * Process a single search hit and optionally add results to the accumulator.
         *
         * @param hit The search hit to process
         * @param accumulator The list to accumulate results
         */
        void process(SearchHit hit, List<T> accumulator);
    }

    /**
     * Performs a PIT based search and collects results into a list.
     *
     * @param <T> The type of items to collect
     * @param client The OpenSearch client
     * @param settings The suggest settings containing timeout configurations
     * @param index The index name to search
     * @param query The query to execute
     * @param pageSize The number of hits per page
     * @param processor The processor to convert each hit into result items
     * @return A list of processed results
     */
    public static <T> List<T> search(final Client client, final SuggestSettings settings, final String index, final QueryBuilder query,
            final int pageSize, final HitProcessor<T> processor) {
        final List<T> results = new ArrayList<>();
        searchWithCallback(client, settings, index, query, pageSize, hit -> processor.process(hit, results));
        return results;
    }

    /**
     * Performs a PIT based search with a callback for each hit.
     *
     * @param client The OpenSearch client
     * @param settings The suggest settings containing timeout configurations
     * @param index The index name to search
     * @param query The query to execute
     * @param pageSize The number of hits per page
     * @param hitCallback The callback to process each search hit
     */
    public static void searchWithCallback(final Client client, final SuggestSettings settings, final String index, final QueryBuilder query,
            final int pageSize, final Consumer<SearchHit> hitCallback) {
        searchWithBatchCallback(client, settings, index, query, pageSize, hits -> {
            for (final SearchHit hit : hits) {
                hitCallback.accept(hit);
            }
        });
    }

    /**
     * Performs a PIT based search with a batch callback for processing hits.
     * This is useful when you need to process hits in batches (e.g. for bulk writes).
     *
     * @param client The OpenSearch client
     * @param settings The suggest settings containing timeout configurations
     * @param index The index name to search
     * @param query The query to execute
     * @param pageSize The number of hits per page
     * @param batchCallback The callback to process each page of search hits
     */
    public static void searchWithBatchCallback(final Client client, final SuggestSettings settings, final String index,
            final QueryBuilder query, final int pageSize, final Consumer<SearchHit[]> batchCallback) {
        final SearchRequestBuilder builder = client.prepareSearch().setQuery(query).setSize(pageSize);
        builder.addSort(SortBuilders.shardDocSort());

        final String pitId = createPit(client, settings, builder.request(), index);
        try {
            builder.setPointInTime(new PointInTimeBuilder(pitId).setKeepAlive(getKeepAlive(settings)));
            Object[] searchAfter = null;
            while (true) {
                if (searchAfter != null) {
                    builder.searchAfter(searchAfter);
                }
                final SearchResponse response = builder.execute().actionGet(settings.getSearchTimeout());
                final SearchHit[] hits = response.getHits().getHits();
                if (hits.length == 0) {
                    break;
                }
                batchCallback.accept(hits);
                searchAfter = hits[hits.length - 1].getSortValues();
            }
        } finally {
            SuggestUtil.deletePitContext(client, pitId);
        }
    }

    /**
     * Gets the total hit count for the given query.
     *
     * @param client The OpenSearch client
     * @param settings The suggest settings containing timeout configurations
     * @param index The index name to search
     * @param query The query to execute
     * @return The total number of hits matching the query
     */
    public static long getTotalHitCount(final Client client, final SuggestSettings settings, final String index, final QueryBuilder query) {

        final SearchResponse response =
                client.prepareSearch().setIndices(index).setQuery(query).setSize(0).execute().actionGet(settings.getSearchTimeout());

        return response.getHits().getTotalHits().value();
    }

    /**
     * Returns the keep alive of a PIT context. The value is configured as the scroll timeout for
     * historical reasons.
     *
     * @param settings The suggest settings containing timeout configurations
     * @return The keep alive of a PIT context
     */
    public static TimeValue getKeepAlive(final SuggestSettings settings) {
        return TimeValue.parseTimeValue(settings.getScrollTimeout(), "keepAlive");
    }

    /**
     * Creates a PIT context for the given indices.
     *
     * <p>OpenSearch rejects a PIT search that carries index names, routing or preference, so the
     * routing and the preference are moved from the given search request to the PIT creation
     * request. The caller must not set the indices on the search request at all.
     *
     * @param client The OpenSearch client
     * @param settings The suggest settings containing timeout configurations
     * @param request The search request the PIT context is created for, or null
     * @param indices The indices the PIT context covers
     * @return The created PIT ID
     * @throws PitUnavailableException if the PIT context could not be created because no shard of the indices is available
     */
    public static String createPit(final Client client, final SuggestSettings settings, final SearchRequest request,
            final String... indices) {
        final CreatePitRequest createPitRequest = new CreatePitRequest(getKeepAlive(settings), true, indices);
        if (request != null) {
            if (request.preference() != null) {
                createPitRequest.setPreference(request.preference());
                request.preference(null);
            }
            if (request.routing() != null) {
                createPitRequest.setRouting(request.routing());
                request.routing((String) null);
            }
        }
        final CreatePitResponse response;
        try {
            response = client.execute(CreatePitAction.INSTANCE, createPitRequest).actionGet(settings.getSearchTimeout());
        } catch (final OpenSearchStatusException e) {
            if (e.status() == RestStatus.SERVICE_UNAVAILABLE) {
                throw new PitUnavailableException("Failed to create a point in time on " + String.join(",", indices)
                        + ": no shard is available. The shards of the index may be unassigned; check the cluster health.", e);
            }
            throw e;
        }
        final String pitId = response.getId();
        if (pitId == null) {
            // partial PIT creation is allowed, so a PIT on indices none of whose shards are available is answered without an ID
            throw new PitUnavailableException("Failed to create a point in time on " + String.join(",", indices)
                    + ": no shard is available (total=" + response.getTotalShards() + ", successful=" + response.getSuccessfulShards()
                    + ", failed=" + response.getFailedShards() + "). The shards of the index may be unassigned; check the cluster health.");
        }
        return pitId;
    }

    /**
     * Runs a PIT based read, retrying while the primary shard of the given index has not started.
     *
     * <p>Another process sharing this index name may have just created it. A yellow wait does not cover that: the
     * search engine reports a newly created index whose primary shard is still initializing as yellow, so
     * {@link #createPit} fails with a {@link PitUnavailableException} right after such a wait has returned. The
     * read is therefore retried with a growing interval until the cluster timeout elapses, the same way
     * {@code SuggestSettings#getSettingsDocument} retries its get of the settings document.</p>
     *
     * @param <T> The type of value the read returns
     * @param client The OpenSearch client
     * @param settings The suggest settings containing timeout configurations
     * @param index The index name the read targets, used only for the wait between retries
     * @param reader The read to retry
     * @return The value returned by {@code reader}
     */
    public static <T> T readWithRetry(final Client client, final SuggestSettings settings, final String index, final Supplier<T> reader) {
        final long deadline =
                System.currentTimeMillis() + TimeValue.parseTimeValue(settings.getClusterTimeout(), "clusterTimeout").millis();
        long interval = PIT_RETRY_INITIAL_INTERVAL;
        while (true) {
            try {
                return reader.get();
            } catch (final PitUnavailableException e) {
                if (System.currentTimeMillis() >= deadline) {
                    throw e;
                }
                if (interval == PIT_RETRY_INITIAL_INTERVAL && logger.isInfoEnabled()) { // first retry only
                    logger.info("A point in time on {} is not available yet, waiting for it", index);
                }
                client.admin().cluster().prepareHealth(index).setWaitForYellowStatus().execute().actionGet(settings.getClusterTimeout());
                try {
                    Thread.sleep(interval);
                } catch (final InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                interval = Math.min(interval * 2, PIT_RETRY_MAX_INTERVAL);
            }
        }
    }
}
