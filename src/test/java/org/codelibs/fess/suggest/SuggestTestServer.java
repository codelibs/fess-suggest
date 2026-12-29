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
package org.codelibs.fess.suggest;

import java.time.Duration;
import java.util.Arrays;

import org.codelibs.fesen.client.HttpClient;
import org.codelibs.fesen.opensearch.action.admin.cluster.health.ClusterHealthResponse;
import org.codelibs.fesen.opensearch.action.admin.indices.refresh.RefreshResponse;
import org.codelibs.fesen.opensearch.common.Priority;
import org.codelibs.fesen.opensearch.common.settings.Settings;
import org.codelibs.fesen.opensearch.transport.client.Client;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Test fixture for an OpenSearch node running in a container, exposed as a
 * fesen-httpclient {@link Client}.
 *
 * <p>
 * The first {@link #start()} of a test run starts the container, every later
 * call shares it, and Testcontainers removes it when the run ends. Each call
 * deletes all indices, so a test starts with an empty node. Docker is required.
 * </p>
 */
public final class SuggestTestServer implements AutoCloseable {

    /**
     * The CodeLibs OpenSearch image, whose analysis-extension plugin provides the
     * reloadable_kuromoji components of {@code suggest_analyzer.json}. Keep the tag
     * in step with {@code opensearch.version} of fess-parent.
     */
    private static final String IMAGE = "ghcr.io/codelibs/fess-opensearch:3.10.1";

    private static final int HTTP_PORT = 9200;

    /**
     * Socket read timeout for the HTTP client, in milliseconds. Without it a
     * request that the node answers with an error before the body is consumed
     * can block forever, which would hang the build instead of failing a test.
     */
    private static final int SOCKET_TIMEOUT_MILLIS = 60000;

    private static GenericContainer<?> node;

    private final String httpAddress;

    private final HttpClient client;

    private SuggestTestServer(final String httpAddress, final HttpClient client) {
        this.httpAddress = httpAddress;
        this.client = client;
    }

    /**
     * Connects an HTTP client to the node, starting it if needed, and deletes all indices.
     *
     * @return the server
     */
    public static SuggestTestServer start() {
        final GenericContainer<?> container = node();
        final String httpAddress = container.getHost() + ":" + container.getMappedPort(HTTP_PORT);
        final HttpClient client = new HttpClient(
                Settings.builder().putList("http.hosts", httpAddress).put("http.socket_timeout", SOCKET_TIMEOUT_MILLIS).build(), null);
        client.admin().indices().prepareDelete("_all").execute().actionGet();
        return new SuggestTestServer(httpAddress, client);
    }

    private static synchronized GenericContainer<?> node() {
        if (node == null) {
            final GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse(IMAGE))//
                    .withEnv("discovery.type", "single-node")//
                    .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")//
                    .withEnv("DISABLE_SECURITY_PLUGIN", "true")//
                    // opensearch.yml of the image refers to this variable; the node does not start without it
                    .withEnv("FESS_DICTIONARY_PATH", "/usr/share/opensearch/config/dictionary")//
                    // AnalyzerSettingsTest needs a filter that the node cannot provide: the Korean one of analysis-nori
                    .withCommand("bash", "-c",
                            "opensearch-plugin remove analysis-nori && exec ./opensearch-docker-entrypoint.sh opensearch")//
                    .withExposedPorts(HTTP_PORT)//
                    .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow")
                            .forPort(HTTP_PORT)
                            .withStartupTimeout(Duration.ofMinutes(3)));
            container.start();
            node = container;
        }
        return node;
    }

    /**
     * Returns the HTTP client that production code is driven with.
     *
     * @return the client
     */
    public Client client() {
        return client;
    }

    /**
     * Returns the {@code host:port} the node is listening on.
     *
     * @return the HTTP address
     */
    public String httpAddress() {
        return httpAddress;
    }

    /**
     * Waits until the cluster, or the given indices, are at least yellow.
     *
     * @param indices the indices to wait for
     */
    public void ensureYellow(final String... indices) {
        final ClusterHealthResponse response = client.admin()
                .cluster()
                .prepareHealth(indices)
                .setWaitForYellowStatus()
                .setWaitForNoRelocatingShards(true)
                .setWaitForEvents(Priority.LANGUID)
                .execute()
                .actionGet();
        if (response.isTimedOut()) {
            throw new IllegalStateException("Timed out waiting for a yellow status: " + response);
        }
    }

    /**
     * Refreshes all indices.
     */
    public void refresh() {
        final RefreshResponse response = client.admin().indices().prepareRefresh().execute().actionGet();
        if (response.getFailedShards() != 0) {
            throw new IllegalStateException("Failed to refresh: " + Arrays.toString(response.getShardFailures()));
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
