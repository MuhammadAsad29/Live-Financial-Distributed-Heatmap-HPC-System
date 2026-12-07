# Real-Time Financial Heatmap & HPC Demo

A Java and C++ demonstration of live cryptocurrency market-data polling, shared-memory analytics, TCP message passing between independent JVM processes, and native OpenMP parallel computation.

> **Scope:** This is an educational market-data and visualization demo. It does not place trades, provide investment advice, or require exchange API credentials.

## What the application does

- **Process A — Shared-memory application:** polls Binance for eight USDT tickers, receives Coinbase ticker messages from Process B, keeps a rolling in-memory history per exchange/symbol, computes analytics with three Java worker threads, and displays a Swing heatmap.
- **Process B — Distributed feed node:** runs as a separate JVM, polls seven Coinbase USD ticker endpoints, and publishes ticker records as JSON lines over TCP on `127.0.0.1:9090`.
- **OpenMP companion:** reads the CSV snapshot exported by Process A and uses C++ OpenMP to calculate price deviations in parallel.

Both Java processes can run on one computer, but each has its own JVM and heap. Their only application-data connection is the TCP socket. In contrast, the analytics workers inside Process A share that process's Java objects and memory.

## Architecture

```mermaid
flowchart LR
    Binance["Binance public REST API<br/>8 USDT tickers"]
    Coinbase["Coinbase public REST API<br/>7 USD products"]

    subgraph B["Process B — DistributedFeedNode (JVM B)"]
        PollB["Coinbase poller<br/>every ~5 seconds"]
        Server["TCP JSON-lines server<br/>127.0.0.1:9090"]
        PollB --> Server
    end

    subgraph A["Process A — SharedMemoryApp (JVM A)"]
        PollA["Binance poller<br/>~2-second delay between polls"]
        Receiver["TCP socket receiver"]
        Store[("SharedMemoryStore<br/>ConcurrentHashMap + 50-sample histories")]
        Master["MasterAggregator"]
        W1["Worker 1<br/>20-sample moving average"]
        W2["Worker 2<br/>price standard deviation"]
        W3["Worker 3<br/>sampled-volume comparison"]
        Barrier["CyclicBarrier (3)"]
        Ledger[("SyncPortfolioLedger<br/>read/write lock + atomic counter")]
        UI["Swing heatmap + HUD"]
        CSV["target/live-prices.csv<br/>atomic snapshot export"]

        PollA --> Store
        Receiver --> Store
        Store --> Master
        Master --> W1
        Master --> W2
        Master --> W3
        W1 --> Barrier
        W2 --> Barrier
        W3 --> Barrier
        Barrier --> Master
        Master --> Ledger
        Ledger --> UI
        Master --> CSV
    end

    subgraph C["Separate C++ process"]
        OpenMP["OpenMP parallel loop<br/>price deviations"]
    end

    Binance --> PollA
    Coinbase --> PollB
    Server <-->|TCP JSON lines| Receiver
    CSV -.->|read when launched| OpenMP
```

## How data flows

1. Process A requests Binance's public 24-hour ticker endpoint with a two-second delay between completed polls. Process B polls each supported Coinbase product sequentially, then waits five seconds before the next polling cycle.
2. Process B serializes each Coinbase `Ticker` as one JSON line. Process A's socket receiver reconnects once per second after a disconnect and inserts received records into its own `SharedMemoryStore`.
3. Process A stores the latest ticker and up to 50 sampled prices and volumes for each `exchange:symbol` key. The exchange is part of the key, so Coinbase and Binance versions of the same symbol remain separate.
4. Every two seconds, the master snapshots the store and submits three jobs to a fixed-size worker pool. Each worker computes one metric for all available symbols. A `CyclicBarrier(3)` makes the workers meet before the master combines their results.
5. The master publishes a consistent analytics result list to the thread-safe ledger. The Swing window refreshes its heatmap and health labels, while the master writes the latest snapshot to `target/live-prices.csv`.
6. The C++ program reads that CSV when it starts. OpenMP parallelizes the per-row deviation calculation; it is a separate consumer, not a continuous Java-to-C++ stream.

## Concurrency concepts in the code

| Concept                              | How this project demonstrates it                                                                                                                                                                                                              |
| ------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Shared memory                        | Process A's poller, socket receiver, analytics workers, and UI access shared application state through `SharedMemoryStore` and the analytics ledger.                                                                                        |
| Distributed memory / message passing | Process B has a separate JVM heap. It sends JSON-lines messages over a loopback TCP socket; it cannot directly access Process A's objects.                                                                                                    |
| Master–worker                       | `MasterAggregator` submits three metric jobs to a three-thread `ThreadPoolExecutor` and combines their results.                                                                                                                           |
| Synchronization                      | `CyclicBarrier` coordinates the metric jobs; `ReentrantReadWriteLock` protects snapshots and ledger updates; `AtomicLong` counts received ticker updates.                                                                               |
| Thread priorities                    | Ingestion and socket-receiver threads use Java's maximum priority, analytics uses normal priority, and the watchdog uses minimum priority. Priorities are scheduling hints, not guarantees.                                                   |
| Liveness monitoring                  | `WatchdogDaemon` checks analytics worker liveness and reports workers active longer than three seconds. The executor manages its worker threads; this watchdog does not restart network services or guarantee recovery from a blocked task. |
| Logical/physical CPU information     | `Runtime.availableProcessors()` reports logical processors. On Windows, the app also attempts a PowerShell/CIM query for physical cores; that value may be unavailable.                                                                     |
| Native parallelism                   | `native/OpenMP_Analytics.cpp` uses OpenMP parallel regions and a reduction to process the exported prices.                                                                                                                                  |

## Metrics and important interpretation

- **Moving average:** arithmetic mean of up to the latest 20 sampled prices for that exchange/symbol.
- **Volatility:** population standard deviation of up to the latest 50 sampled prices. This is an absolute price-unit value, not annualized financial volatility.
- **Volume comparison:** percentage difference between the latest sampled volume and the mean of earlier sampled volume values in the local 50-sample buffer.
- **Heatmap change:** Binance provides its 24-hour percentage change. Coinbase's percentage is calculated between successive successful polls within the current Process B lifetime.

These are REST-poll samples, not trade-by-trade WebSocket events or candle data. Coinbase USD products are mapped to the same `*USDT` symbol labels used by the Binance feed for grouping; their prices remain USD quotes and are not converted. In particular, exchange ticker volume is a rolling 24-hour figure, so the displayed volume comparison is only a comparison of sampled 24-hour values—not a reliable short-interval trade-volume spike signal. The histories reset when Process A restarts.

## Project layout

```text
.gitignore
pom.xml
README.md
src/main/java/com/financialhpc/
  SharedMemoryApp.java
  DistributedFeedNode.java
  concurrent/
    AnalyticsMetric.java
    ArrayComputeWorker.java
    HyperThreadDetector.java
    MasterAggregator.java
    PriorityManager.java
    SyncPortfolioLedger.java
    WatchdogDaemon.java
    WorkerHealthRegistry.java
  data/
    BinanceTickerFetcher.java
    CoinbaseTickerFetcher.java
    JsonSupport.java
    SharedMemoryStore.java
  distributed/
    BroadcastServer.java
    DistributedReceiver.java
  model/
    AnalyticsResult.java
    MarketSeries.java
    Ticker.java
  ui/
    HeatmapFrame.java
    HeatmapPanel.java
native/
  OpenMP_Analytics.cpp
```

## Requirements

- **JDK 17 or newer** (the Maven compiler release is set to 17).
- **Apache Maven 3.8 or newer**.
- Internet access to the public Binance and Coinbase REST APIs.
- **Visual Studio 2022** with the Desktop development with C++ workload to build the optional OpenMP program.

The Java project uses Jackson Databind and Jackson JSR-310 (`2.18.2`) for JSON and `Instant` serialization. HTTP, sockets, Swing, and concurrency use the JDK.

## Build and run in VS Code

1. Install JDK 17 or newer and Maven, then open the project root in VS Code. The Extension Pack for Java is recommended.
2. Open **Terminal → New Terminal** and build:

   ```powershell
   mvn clean package
   ```
3. In **Terminal 1**, start Process B:

   ```powershell
   mvn exec:java "-Dexec.mainClass=com.financialhpc.DistributedFeedNode"
   ```

   Wait until it reports that it is listening on port `9090`.
4. In **Terminal 2**, start Process A:

   ```powershell
   mvn exec:java "-Dexec.mainClass=com.financialhpc.SharedMemoryApp"
   ```

   A Swing heatmap window should open. Process A will retry the socket connection if Process B is not available yet. Stop each process with `Ctrl+C` in its terminal, or close the Process A window.

The CSV snapshot is written relative to the project root at `target/live-prices.csv`. It is replaced as new analytics snapshots are produced.

## Build and run the OpenMP companion

1. In Visual Studio 2022, create a C++ Console App and add `native/OpenMP_Analytics.cpp` to the project.
2. In **Project Properties → C/C++ → Language → OpenMP Support**, select **Yes (/openmp)**.
3. Set **Project Properties → Debugging → Working Directory** to this Java project root. Alternatively, pass the CSV file path as the program's command-line argument.
4. Start Process A and wait for `target/live-prices.csv` to be created. Build and run the C++ program.

The C++ program reads the file once at launch, prints the OpenMP thread IDs, then computes each price's percentage deviation from the mean. Run it again to consume a newer CSV snapshot.

## Push this project to GitHub

For a first-time public GitHub publication, open PowerShell in the project root, authenticate, then create and push the repository:

```powershell
gh auth login
git init
git branch -M main
git add .gitignore README.md pom.xml src native
git commit -m "Initial project import"
gh repo create realtime-financial-hpc --public --source=. --remote=origin --push
```

Use `--private` instead of `--public` if you want a private repository. For an existing GitHub repository, initialize and commit as above, then connect and push:

```powershell
git remote add origin https://github.com/MuhammadAsad29/Live Financial Distributed Heatmap & HPC System.git
git push -u origin main
```

After the initial push, publish later changes with:

```powershell
git add README.md pom.xml src native .gitignore
git commit -m "Describe your changes"
git push
```
