# Fess Suggest

[![Java CI with Maven](https://github.com/codelibs/fess-suggest/actions/workflows/maven.yml/badge.svg)](https://github.com/codelibs/fess-suggest/actions/workflows/maven.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![Maven Repository](https://img.shields.io/badge/Maven-maven.codelibs.org-blue)](https://maven.codelibs.org/release/org/codelibs/fess/fess-suggest/)

A Java library that provides search suggestions on top of OpenSearch/Elasticsearch. It offers auto-completion, query suggestions, and popular word analytics for search applications.

## Key Features

- **Query Suggestions**: Auto-completion and search suggestions
- **Multi-language Support**: Built-in support for Japanese text processing with Kuromoji analyzer
- **Popular Words Analytics**: Track and analyze frequently searched terms
- **Text Processing**: Configurable converters and normalizers for text transformation
- **OpenSearch Integration**: Stores suggestions in OpenSearch/Elasticsearch indices
- **Asynchronous Operations**: Non-blocking suggestion requests with callback support
- **Index Management**: Index creation, switching, and cleanup
- **Customizable Scoring**: User boost, document frequency, and query frequency weighting

## Technology Stack

- **Java**: 21+ (configured via parent POM)
- **fesen-httpclient**: OpenSearch/Elasticsearch client (provided scope)
- **Apache Lucene**: Query parsing and text analysis
- **ICU4J** (optional): only needed for `ICUNormalizer`
- **JUnit 4**: Testing framework
- **Maven**: Build and dependency management

## Quick Start

### Prerequisites

- Java 21 or higher
- OpenSearch/Elasticsearch cluster (2.x+ recommended) with the CodeLibs [analysis-extension](https://github.com/codelibs/opensearch-analysis-extension) plugin; the suggest analyzers use its `reloadable_kuromoji_*` tokenizer and filters
- Maven 3.8+ for building from source

### Installation

Releases are published to the CodeLibs Maven repository rather than Maven Central, so declare it
in your `pom.xml` first:

```xml
<repositories>
    <repository>
        <id>codelibs.org</id>
        <name>CodeLibs Repository</name>
        <url>https://maven.codelibs.org/release/</url>
    </repository>
</repositories>
```

Then add the dependencies:

```xml
<dependency>
    <groupId>org.codelibs.fess</groupId>
    <artifactId>fess-suggest</artifactId>
    <version>15.10.0</version>
</dependency>
<!-- Provided scope in fess-suggest, so it is not pulled in transitively -->
<dependency>
    <groupId>org.codelibs.fesen.client</groupId>
    <artifactId>fesen-httpclient</artifactId>
    <version>3.10.0</version>
</dependency>
```

### Basic Usage

#### 1. Create Suggester Instance

```java
import org.codelibs.fess.suggest.Suggester;
import org.codelibs.fesen.opensearch.transport.client.Client;

// client is a fesen-httpclient Client, for example org.codelibs.fesen.client.HttpClient
String suggestId = "my-suggest-index";
Suggester suggester = Suggester.builder().build(client, suggestId);
suggester.createIndexIfNothing(); // required before indexing and searching
```

#### 2. Add Suggestion Documents

```java
import org.codelibs.fess.suggest.entity.SuggestItem;

// Create suggestion item with words, readings, and metadata
String[][] readings = new String[2][];
readings[0] = new String[]{"search"};
readings[1] = new String[]{"engine"};

String[] fields = new String[]{"content"};
String[] tags = new String[]{"technology", "search"};
String[] roles = new String[]{"admin", "user"};

SuggestItem item = new SuggestItem(
    new String[]{"search", "engine"},             // words, joined with a space
    readings,                                     // readings of each word
    fields,                                       // source fields
    1L,                                           // document frequency
    0L,                                           // query frequency
    1.0f,                                         // boost score
    tags,                                         // categorization tags
    roles,                                        // access roles
    null,                                         // languages
    SuggestItem.Kind.DOCUMENT                     // suggestion type
);

suggester.indexer().index(item);
suggester.refresh(); // make it searchable immediately
```

#### 3. Get Suggestions

```java
import org.codelibs.fess.suggest.request.suggest.SuggestResponse;

// Synchronous suggestion request
SuggestResponse response = suggester.suggest()
    .setQuery("sea")                    // user input
    .setSize(10)                        // max suggestions
    .addRole("user")                    // items with roles are returned only for those roles
    .execute()
    .getResponse();

// Process suggestions
response.getItems().forEach(item -> {
    System.out.println("Suggestion: " + item.getText());
});
```

#### 4. Asynchronous Suggestions

```java
suggester.suggest()
    .setQuery("sea")
    .addRole("user")
    .execute()
    .then(response -> {
        // Handle successful response
        response.getItems().forEach(item -> 
            System.out.println("Async suggestion: " + item.getText())
        );
    })
    .error(throwable -> {
        // Handle error
        System.err.println("Error: " + throwable.getMessage());
    });
```

## Advanced Usage

### Index from Existing Documents

```java
import org.codelibs.fess.suggest.index.contents.document.ESSourceReader;

// Index suggestions from existing Elasticsearch documents
DocumentReader reader = new ESSourceReader(
    client,
    suggester.settings(),
    "content-index"         // source index
);

suggester.indexer()
    .indexFromDocument(() -> reader, 100, () -> {})  // 100 documents per request, no wait between requests
    .getResponse();
```

### Index from Query Logs

```java
import org.codelibs.fess.suggest.index.contents.querylog.QueryLog;

// Add suggestions from search query logs.
// The first argument is a query string: its terms on a supported field ("content" by default)
// become the suggestion. The second is an optional filter query.
QueryLog queryLog = new QueryLog("content:search AND content:engine", null);
suggester.indexer().indexFromQueryLog(queryLog);
```

### Popular Words Analytics

```java
import org.codelibs.fess.suggest.request.popularwords.PopularWordsResponse;

PopularWordsResponse popularWords = suggester.popularWords()
    .setSize(20)                    // up to 20 words; by default only words logged 10 times or more
    .execute()
    .getResponse();

popularWords.getItems().forEach(item -> {
    System.out.println("Popular: " + item.getText() + 
                      " (freq: " + item.getQueryFreq() + ")");
});
```

### Custom Text Processing

```java
import org.codelibs.fess.suggest.converter.ReadingConverterChain;
import org.codelibs.fess.suggest.normalizer.ICUNormalizer;

Suggester customSuggester = Suggester.builder()
    .readingConverter(new ReadingConverterChain()) // an empty chain uses the text itself as the reading
    .normalizer(new ICUNormalizer("Any-Lower")) // needs com.ibm.icu:icu4j on the class path
    .build(client, "custom-suggest");
```

## Configuration Options

### Suggester Settings

```java
import org.codelibs.fess.suggest.entity.ElevateWord;

// Do not suggest words containing "spam"; true also removes those already indexed
suggester.indexer().addBadWord("spam", true);

// Promote a word
suggester.indexer().addElevateWord(
    new ElevateWord("priority", 2.0f,
        Collections.singletonList("priority"),  // readings
        Collections.singletonList("content"),   // fields
        null,                                   // tags
        null),                                  // roles
    true);                                      // apply to the index
```

### System Properties

`DefaultContentsParser` reads these JVM system properties when it is created. See its Javadoc for the exact rules.

| Property | Default | Description |
|----------|---------|-------------|
| `fess.suggest.compound.enabled` | `true` | Add a candidate for each run of adjacent nouns (compound word) found from the part of speech of the tokenizer |
| `fess.suggest.compound.max.tokens` | `5` | Maximum number of tokens in a compound word (at least 2) |
| `fess.suggest.compound.max.length` | `20` | Maximum number of characters in a compound word (capped at 30) |
| `fess.suggest.compound.break.chars` | ASCII, full-width and Japanese brackets | Characters that break a run; a token containing one is never part of a compound word (empty: none) |
| `fess.suggest.compound.break.tokens` | `ら` | Comma-separated token surfaces that break a run (exact, case-sensitive match; empty: none) |
| `fess.suggest.fragment.filter.enabled` | `true` | Exclude meaningless fragments (sokuon/long-vowel-only or symbol-only words; single ASCII letters, digits and kana, and words starting with a small kana or a long vowel mark, for `ja` or no language) |
| `fess.suggest.fragment.inflection.enabled` | `true` | Exclude inflected adjective forms that are not words (`なかっ`, `大き`); independent of the filter flag |
| `fess.suggest.fragment.latin.short.enabled` | `false` | Also exclude 2-character ASCII words (only with the filter enabled) |
| `fess.suggest.fragment.single.han.enabled` | `false` | Also exclude a single han character (only with the filter enabled) |

### Request Parameters

```java
SuggestResponse response = suggester.suggest()
    .setQuery("search term")
    .setSize(10)                           // max results
    .addTag("category")                    // filter by tag
    .addRole("user")                       // filter by role
    .addLang("en")                         // language preference
    .addLang("ja")
    .addField("title")                     // filter by source field
    .execute()
    .getResponse();
```

## Project Structure

```
src/
├── main/java/org/codelibs/fess/suggest/
│   ├── Suggester.java              # Main suggester API
│   ├── SuggesterBuilder.java       # Builder pattern implementation
│   ├── entity/
│   │   ├── SuggestItem.java        # Core suggestion data structure
│   │   └── ElevateWord.java        # Promoted words configuration
│   ├── request/                    # Request/Response handling
│   │   ├── suggest/                # Suggestion requests
│   │   └── popularwords/           # Popular words requests
│   ├── index/                      # Indexing functionality
│   │   ├── SuggestIndexer.java     # Main indexing API
│   │   ├── contents/               # Content parsers and readers
│   │   └── writer/                 # Index writing strategies
│   ├── converter/                  # Text conversion utilities
│   ├── normalizer/                 # Text normalization
│   ├── analysis/                   # Custom analyzers
│   └── settings/                   # Configuration management
├── main/resources/
│   ├── suggest_indices/            # Index mappings and settings
│   └── suggest_settings/           # Default configurations
└── test/                          # Test suite
```

## Development

### Building from Source

```bash
# Clone the repository
git clone https://github.com/codelibs/fess-suggest.git
cd fess-suggest

# Compile the project
mvn compile

# Run tests
mvn test

# Package JAR
mvn package

# Install to local repository
mvn install
```

### Code Quality Commands

```bash
# Format code (Eclipse formatter)
mvn formatter:format

# Check/apply license headers
mvn license:check
mvn license:format

# Generate test coverage report
mvn jacoco:prepare-agent test jacoco:report

# Generate API documentation
mvn javadoc:javadoc
```

### Testing

The project uses JUnit 4. Integration tests run against OpenSearch in a container started by
Testcontainers, so a working Docker daemon is required:

```bash
# Run all tests
mvn test

# Run specific test class
mvn test -Dtest=SuggesterTest

# Debug tests (waits for a debugger on port 5005)
mvn surefire:test -Dmaven.surefire.debug=true
```

### Running Tests with Coverage

```bash
mvn clean jacoco:prepare-agent test jacoco:report
```

Coverage reports are generated in `target/site/jacoco/`.

## Common Use Cases

### E-commerce Search

```java
// Product search suggestions
SuggestItem product = new SuggestItem(
    new String[]{"iPhone", "15", "Pro"},
    new String[][]{{"iphone"}, {"15"}, {"pro"}},
    new String[]{"content"},
    1L,                                 // document frequency
    0L,                                 // query frequency
    1.5f,                               // boost popular products
    new String[]{"electronics", "mobile"},
    new String[]{"customer"},
    null,                               // languages
    SuggestItem.Kind.DOCUMENT
);
suggester.indexer().index(product);
```

### Content Management

```java
// Article/blog suggestions
DocumentReader reader = new ESSourceReader(
    client, 
    suggester.settings(), 
    "articles-index"
);
suggester.indexer().indexFromDocument(() -> reader, 50, () -> {});
```

### Search Analytics

```java
// Track user queries for analytics
QueryLog userQuery = new QueryLog("content:machine AND content:learning", null);
suggester.indexer().indexFromQueryLog(userQuery);

// Get trending searches
PopularWordsResponse trending = suggester.popularWords()
    .setSize(10)
    .execute()
    .getResponse();
```

## Troubleshooting

### Common Issues

**Index Creation Fails**
- Verify OpenSearch cluster is accessible
- Check index permissions and mappings
- Ensure sufficient cluster resources

**Suggestions Not Appearing**
- Confirm documents are indexed: `suggester.refresh()`
- Check query formatting and filters
- Verify analyzer configurations

**Performance Issues**
- Increase thread pool size in SuggesterBuilder
- Optimize batch sizes for indexing operations
- Review OpenSearch cluster performance

**Memory Usage**
- Configure appropriate JVM heap settings
- Monitor index sizes and optimize mappings
- Use streaming for large data imports

### Debug Logging

Enable debug logging for detailed troubleshooting:

```properties
# log4j2.properties
logger.suggest.name = org.codelibs.fess.suggest
logger.suggest.level = debug
```

## Contributing

1. Fork the repository
2. Create a feature branch: `git checkout -b feature/amazing-feature`
3. Follow coding standards: `mvn formatter:format`
4. Add tests for new functionality
5. Ensure all tests pass: `mvn test`
6. Check license headers: `mvn license:format`
7. Commit changes: `git commit -m 'Add amazing feature'`
8. Push to branch: `git push origin feature/amazing-feature`
9. Open a Pull Request

### Code Style

- Use Eclipse formatter configuration (`src/config/eclipse/formatter/java.xml`)
- Follow existing naming conventions
- Add JavaDoc for public APIs
- Write unit and integration tests

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](LICENSE) file for details.

