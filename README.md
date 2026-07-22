# ☁ LogCloud Studio

> **Enterprise-Grade Cloud Log Analysis & Intelligence Platform**
> _Built with Java 17 · JavaFX · NIO · Multi-threading · Maven_

[![Java](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![JavaFX](https://img.shields.io/badge/UI-JavaFX%2017-blue?logo=java&logoColor=white)](https://openjfx.io/)
[![Maven](https://img.shields.io/badge/Build-Maven%203.9-red?logo=apachemaven&logoColor=white)](https://maven.apache.org/)
[![JUnit](https://img.shields.io/badge/Tests-JUnit%205-green?logo=junit5&logoColor=white)](https://junit.org/junit5/)
[![License](https://img.shields.io/badge/License-MIT-yellow)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Windows%2010%2F11-0078D7?logo=windows&logoColor=white)](https://www.microsoft.com/windows)
[![Architecture](https://img.shields.io/badge/Architecture-Clean%20MVC-9b59b6)](/)
[![Status](https://img.shields.io/badge/Status-Active-brightgreen)](/)

---

## 📋 Table of Contents

1. [What is LogCloud Studio?](#-what-is-logcloud-studio)
2. [Why Does This Application Exist?](#-why-does-this-application-exist)
3. [Real-World Use Cases](#-real-world-use-cases)
4. [Key Features](#-key-features)
5. [Tech Stack](#-tech-stack)
6. [System Requirements](#-system-requirements)
7. [How to Open the Project](#-how-to-open-the-project)
8. [How to Run the Application](#-how-to-run-the-application)
9. [How to Operate the App](#-how-to-operate-the-app)
10. [How to Run Tests](#-how-to-run-tests)
11. [Project Structure](#-project-structure)
12. [Architecture](#-architecture)
13. [Design Patterns Used](#-design-patterns-used)
14. [Supported Log Formats](#-supported-log-formats)
15. [Performance Benchmarks](#-performance-benchmarks)
16. [Troubleshooting](#-troubleshooting)
17. [FAQ](#-faq)

---

## ☁ What is LogCloud Studio?

**LogCloud Studio** is a **desktop application** built in Java that lets developers, system administrators,
and DevOps engineers **open, analyze, search, and export log files** — even files as large as **50 GB to 100 GB+**
— without crashing, freezing, or running out of memory.

It runs on **Windows** as a standalone JavaFX desktop application with a premium dark interface.
Unlike basic text editors or terminal tools, LogCloud Studio gives you:

- A **visual dashboard** showing error counts, warnings, throughput, and elapsed time — live while processing
- A **color-coded, sortable table** of every log entry parsed from your file
- **Real-time keyword filtering** to find exactly the log line you are looking for
- **Export to CSV** so you can open results in Excel or share with your team

> Think of it as **Microsoft's Event Viewer**, but smarter, faster, and built for large-scale cloud application log files.

---

## 🚨 Why Does This Application Exist?

### The Problem Every Developer, DevOps, and Company Faces

When a **cloud application crashes**, goes slow, or behaves unexpectedly in production,
the first thing engineers do is **check the logs**. But here is the challenge:

| Real-World Problem | How It Hurts |
|--------------------|--------------|
| Log files are **gigabytes in size** | Notepad, VS Code, and text editors **crash or freeze** trying to open them |
| Finding one error in **50 million lines** | Using Ctrl+F in a text editor is impossible — it takes forever |
| Logs come in **different formats** | AWS CloudWatch, Apache, Log4j, Nginx all look different |
| Waiting hours to analyze logs | Shell grep is slow on large files without multi-threading |
| No visual summary of errors/warnings | You have to manually count errors — no dashboard, no chart |
| Tools run out of RAM | Loading a 10GB file into memory crashes the program |
| No easy export | You find the errors but cannot easily share them |

### How LogCloud Studio Solves Each Problem

| Problem | LogCloud Studio Solution |
|---------|--------------------------|
| Files too large to open | Java NIO Memory-Mapped Files — reads 64MB chunks, never loads full file into RAM |
| Too slow to search | Multi-threaded Producer-Consumer pipeline — reads and parses simultaneously |
| Different log formats | Auto-detects Log4j, Apache Combined, and Generic formats automatically |
| No visual summary | Live dashboard — errors, warnings, throughput, elapsed time update in real time |
| No export | CSV export built in — one click to save results |
| OutOfMemoryError crashes | Guaranteed constant memory — stays flat even on 100GB files |

---

## 🌍 Real-World Use Cases

### 1. Healthcare and Banking Applications (24/7 uptime systems)
Hospital software, banking systems, and trading platforms run 24/7. When they fail at 2 AM,
on-call engineers must quickly scan days worth of logs to find what went wrong.
LogCloud Studio lets them load, filter by ERROR, and pinpoint the crash in seconds.

### 2. E-Commerce Applications (Peak traffic events)
During Diwali sales or Black Friday, e-commerce platforms log millions of events per hour.
Engineers need to quickly see if payment failures, timeout errors, or database exceptions are happening.
LogCloud Studio live stats dashboard shows error counts in real time.

### 3. Web Servers and APIs (Apache / Nginx logs)
Every HTTP request to a web server creates a log line. For a popular website, that is 100,000+ lines per hour.
LogCloud Studio can load Apache Combined log files and instantly show how many 404s, 500s,
and successful requests occurred.

### 4. Manufacturing and IoT Systems
Industrial machines and IoT sensors generate constant log streams.
Engineers need to find abnormal readings in weeks of log history.
LogCloud Studio processes these large historical log dumps instantly.

### 5. Security and Audit Teams (Log forensics)
Security teams investigate incidents by reviewing audit logs.
They need to search for specific user IDs, IP addresses, or actions across terabytes of security logs.
LogCloud Studio keyword filter makes this instant.

### 6. Java Developers (Local debugging)
During development, Log4j/Logback log files can grow large quickly.
Instead of scrolling through thousands of lines in IntelliJ or VS Code,
developers open the file in LogCloud Studio and filter for their specific class or exception.

---

## ✨ Key Features

| Feature | What It Does |
|---------|-------------|
| Zero OutOfMemory Guarantee | Files are never fully loaded — streamed as 64MB NIO memory-mapped chunks. Works on any file size |
| Multi-threaded Pipeline | Producer threads read I/O; Consumer threads parse — runs in parallel on all CPU cores |
| Live Keyword Filter | Type in the search box — table updates instantly without re-running analysis |
| Real-Time Dashboard | Errors, Warnings, Total Lines, Throughput (lines/sec), Elapsed Time — all live |
| Auto Format Detection | Automatically detects Apache Combined, Log4j/Logback, and Generic log formats |
| CSV Export | Export your filtered/analyzed results to a CSV file — open in Excel |
| Custom Window Controls | Minimize, Maximize, Close buttons — proper native-style window management |
| Color-Coded Log Levels | ERROR = Red / WARN = Yellow / INFO = Cyan / DEBUG = Green |
| Premium Dark Theme | GitHub-inspired dark UI with glassmorphism cards and glow effects |
| Full Test Suite | JUnit 5 + Mockito unit tests for all engine components |

---

## 🛠 Tech Stack

### Core Language and Platform

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| Java | 17 LTS | Industry-standard for enterprise desktop and server apps. Long-Term Support — stable for production |
| Maven | 3.9.6 (bundled) | Build tool — manages dependencies, compiles code, runs tests, launches app. Bundled inside the project folder |

### User Interface

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| JavaFX | 17.0.2 | Java modern UI framework for desktop apps. Provides TableView, Button, ProgressBar, ComboBox, FXML layout |
| FXML | JavaFX standard | XML-based UI layout language — separates UI design from Java logic (like HTML for desktop apps) |
| JavaFX CSS | Custom | Styles the entire application — dark theme, colors, fonts, animations, glassmorphism cards |

### File I/O and Performance Engine

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| Java NIO (FileChannel, MappedByteBuffer) | Java built-in | Memory-Mapped File I/O — maps sections of a file directly to OS virtual memory without loading it all into RAM |
| Java Concurrency (ExecutorService, BlockingQueue, CompletableFuture, AtomicLong) | Java built-in | Powers the Producer-Consumer pipeline. Multiple threads read and parse files simultaneously |

### Export Libraries

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| Apache Commons CSV | 1.10.0 | Writes properly formatted CSV files — handles commas, quotes, special characters correctly |
| Apache PDFBox | 3.0.2 | Creates PDF reports of analysis results |
| Apache POI (SXSSF) | 5.2.5 | Exports results to Excel .xlsx files. Uses streaming mode so even millions of rows do not crash |

### JSON Processing

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| Jackson Databind | 2.17.0 | Converts Java objects to/from JSON. Used for JsonExporter and configuration |
| Jackson JSR310 | 2.17.0 | Handles Java 8+ date/time types (LocalDateTime) in JSON |
| Google Gson | 2.10.1 | Lightweight JSON for config file reading |

### Charts and Visualization

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| JFreeChart | 1.5.4 | Generates bar charts, line charts, and pie charts of log statistics rendered inside JavaFX |

### Logging

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| SLF4J API | 2.0.12 | Logging facade — the app uses log.info(), log.error() etc. without caring which logging system is underneath |
| Logback Classic | 1.5.3 | The actual logging implementation — writes app logs to console and configured log files |

### Testing

| Technology | Version | Why It Is Used |
|------------|---------|----------------|
| JUnit 5 Jupiter | 5.10.2 | Industry-standard Java unit testing framework. @Test, @BeforeEach, @ParameterizedTest annotations |
| Mockito | 5.11.0 | Creates mock objects in tests — lets you test classes without needing real files or databases |

---

## 💻 System Requirements

| Requirement | Minimum | How to Check |
|-------------|---------|-------------|
| Operating System | Windows 10 or Windows 11 | — |
| Java JDK | Java 17 or higher | Open PowerShell and type: java -version |
| RAM | 4 GB available | Check Task Manager > Performance > Memory |
| Disk Space | 500 MB free | — |
| Maven | NOT required | Maven 3.9.6 is bundled inside the project folder |
| Internet (first run only) | Required | Maven downloads dependencies on first build |

### How to Check Your Java Version

Open PowerShell or Command Prompt and type:

```powershell
java -version
```

You should see output like:
```
java version "17.0.x" 2024-xx-xx LTS
Java(TM) SE Runtime Environment ...
```

> If you see "java is not recognized" — install Java 17 from:
> https://adoptium.net/temurin/releases/?version=17

---

## 📂 How to Open the Project

### Option A — Open in VS Code (Recommended)

1. Open **Visual Studio Code**
2. Click **File** → **Open Folder**
3. Navigate to:
   ```
   C:\Users\Jagan\OneDrive\Desktop\Java Bootcamp project\OmniLogVisualizer
   ```
4. Click **Select Folder**
5. VS Code will automatically detect it as a Maven Java Project
6. Wait for the Java Language Server to finish indexing (bottom status bar shows "Indexing...")

> **Tip:** Install the **Extension Pack for Java** in VS Code for the best experience.
> Press Ctrl+Shift+X → search "Extension Pack for Java" → Install

### Option B — Open in IntelliJ IDEA

1. Open **IntelliJ IDEA**
2. Click **File** → **Open**
3. Navigate to the `OmniLogVisualizer` folder
4. Select the **`pom.xml`** file → click **Open as Project**
5. IntelliJ will import all Maven dependencies automatically (takes 1-5 minutes on first open)

---

## 🚀 How to Run the Application

> **Maven is already bundled** inside the `apache-maven-3.9.6\` folder.
> You do NOT need to install Maven separately.

### Method 1 — From VS Code Terminal (Recommended)

1. In VS Code, open the integrated terminal: **Ctrl + `** (backtick key)
2. Run these commands one at a time:

```powershell
# Step 1: Clean and compile the project
.\apache-maven-3.9.6\bin\mvn.cmd clean compile

# Step 2: Launch the application
.\apache-maven-3.9.6\bin\mvn.cmd javafx:run
```

The **LogCloud Studio** window will appear on your desktop.

### Method 2 — One-Line Quick Launch

```powershell
.\apache-maven-3.9.6\bin\mvn.cmd clean javafx:run
```

### Method 3 — From Windows PowerShell (Outside VS Code)

```powershell
cd "C:\Users\Jagan\OneDrive\Desktop\Java Bootcamp project\OmniLogVisualizer"
.\apache-maven-3.9.6\bin\mvn.cmd clean javafx:run
```

### Method 4 — Using System-Installed Maven

```bash
cd "C:\Users\Jagan\OneDrive\Desktop\Java Bootcamp project\OmniLogVisualizer"
mvn clean javafx:run
```

> **Important:** The app opens as a **separate desktop window** — it is NOT a web page.
> Look for a new window appearing on your Windows taskbar.

---

## 🖥 How to Operate the App

### Application Window Layout

```
+------------------------------------------------------------------+
| [Cloud]  LogCloud Studio  v1.0                      [-] [O] [X] |  <- Title Bar
+------------------------------------------------------------------+
| File  |  Analysis  |  Help                                       |  <- Menu Bar
+------------------------------------------------------------------+
| [Open File] [Start] [Cancel]  Format:[v]  [Filter...]  [Export]  |  <- Toolbar
+--------------+---------------------------------------------------+
|              |  #  | Timestamp | Level | Logger | Message        |
|  ANALYSIS    +---------------------------------------------------+
|  OVERVIEW    |                                                   |
|              |        Log entries appear here after analysis     |
|  FILE        |                                                   |
|  TOTAL LINES |                                                   |
|  ERRORS      |                                                   |
|  WARNINGS    |                                                   |
|              |                                                   |
|  PERFORMANCE |                                                   |
|  THROUGHPUT  |                                                   |
|  ELAPSED     |                                                   |
|  PARSE FAILS |                                                   |
+--------------+---------------------------------------------------+
| [dot] Ready - open a log file to begin.   [====]  LogCloud v1.0  |  <- Status Bar
+------------------------------------------------------------------+
```

### Step 1 — Open a Log File

- Click the **📂 Open File** button in the toolbar
- OR go to **File** menu → **Open Log File...**
- A file picker dialog will open — select any `.log`, `.txt`, or `.gz` file
- The file name and size will appear in the **left stats panel** under FILE
- The **Start Analysis** button will become enabled

> **Don't have a log file?** Create a file called `test.log` with this content:
>
> ```
> 2024-01-15 10:23:45,123 [main] INFO  com.app.Main - Application started
> 2024-01-15 10:23:46,456 [worker-1] ERROR com.app.Database - Connection failed
> 2024-01-15 10:23:47,789 [worker-1] WARN  com.app.Cache - Cache miss ratio high
> ```

### Step 2 — Select Log Format (Optional)

Use the **Format** dropdown in the toolbar:

| Option | Use For |
|--------|---------|
| Log4j/Logback | Java application logs — Spring Boot, Hibernate, Tomcat |
| Apache Combined | Web server access logs — Apache HTTPD, Nginx |
| Generic | Plain text logs with a timestamp at the start |

> **Tip:** Leave it on the default — the engine auto-detects most formats automatically.

### Step 3 — Start Analysis

- Click **▶ Start Analysis** button OR press **F5**
- The **progress bar** at the bottom starts animating
- The **left dashboard** updates in real time — errors, warnings, throughput change live
- The **status dot** turns blue to indicate processing is active

### Step 4 — View Log Results

After analysis completes the log table fills with every parsed log entry:

| Column | What It Shows |
|--------|--------------|
| `#` | Line number in the original log file |
| `Timestamp` | When the event happened |
| `Level` | ERROR (Red) / WARN (Yellow) / INFO (Cyan) / DEBUG (Green) / TRACE (Grey) |
| `Logger / Module` | Which Java class or module generated this log |
| `Message` | The actual log message text |

### Step 5 — Filter and Search the Results

- Click the **Filter entries...** text box in the toolbar
- Start typing any keyword — e.g., `ERROR`, `NullPointer`, `timeout`, `database`
- The table **instantly filters** to show only matching rows
- Clear the box to show all entries again

### Step 6 — Export Results

- After analysis completes, click the **📥 Export** button in the toolbar
- A save dialog will appear — choose where to save your CSV file
- Open the CSV in Microsoft Excel, Google Sheets, or any spreadsheet app

### Step 7 — Cancel Analysis (if needed)

- Click the **⏹ Cancel** button OR press **Escape**
- The analysis will stop gracefully — partial results are preserved

### Window Controls

| Button | Action |
|--------|--------|
| **—** (Minimize) | Minimizes the window to the Windows taskbar |
| **□** (Maximize) | Makes the window fill the entire screen. Click again to restore |
| **✕** (Close) | Closes the application. Also accessible via File → Exit |
| **Drag title bar** | Click and drag the `☁ LogCloud Studio` text area to move the window |

---

## 🧪 How to Run Tests

```powershell
# Run ALL unit tests
.\apache-maven-3.9.6\bin\mvn.cmd test

# Run a specific test class
.\apache-maven-3.9.6\bin\mvn.cmd test -Dtest=LogParserTest
.\apache-maven-3.9.6\bin\mvn.cmd test -Dtest=CsvExporterTest
.\apache-maven-3.9.6\bin\mvn.cmd test -Dtest=SearchEngineTest
.\apache-maven-3.9.6\bin\mvn.cmd test -Dtest=StatisticsCollectorTest

# Run tests with full verbose output
.\apache-maven-3.9.6\bin\mvn.cmd test -Dsurefire.failIfNoSpecifiedTests=false
```

### Test Coverage

| Test Class | What It Tests |
|------------|--------------|
| `LogParserTest` | Parses sample log lines from all 3 formats — verifies timestamp, level, message extraction |
| `CsvExporterTest` | Exports mock log entries to CSV — verifies headers, delimiters, row count |
| `SearchEngineTest` | Tests keyword and regex search across a sample log dataset |
| `ChunkReaderTest` | Tests the 64MB chunk reading from a memory-mapped file |
| `MemoryMappedFileReaderTest` | Tests NIO file mapping, BOM detection, and large file chunking |
| `StatisticsCollectorTest` | Verifies error/warn counters, throughput calculation, and thread-safety |

---

## 📁 Project Structure

```
OmniLogVisualizer/                            <- Project root
|
+-- pom.xml                                   <- Maven build file (dependencies, plugins)
+-- README.md                                 <- This documentation file
+-- apache-maven-3.9.6/                       <- Bundled Maven - NO install needed
|   +-- bin/
|       +-- mvn.cmd                           <- Use this to build and run the app
|
+-- src/
    |
    +-- main/                                 <- Production source code
    |   +-- java/com/omnilog/
    |   |   |
    |   |   +-- app/
    |   |   |   +-- AppLauncher.java          <- Static main() entry point
    |   |   |   +-- OmniLogApp.java           <- JavaFX Application class + Stage setup
    |   |   |   +-- AnalysisService.java      <- Orchestrates the full analysis pipeline
    |   |   |
    |   |   +-- controller/
    |   |   |   +-- DashboardController.java  <- Main UI controller - all button handlers
    |   |   |   +-- ExportController.java     <- Export dialog management
    |   |   |   +-- SearchController.java     <- Search panel interactions
    |   |   |
    |   |   +-- config/
    |   |   |   +-- Constants.java            <- All magic numbers and string constants
    |   |   |   +-- ConfigManager.java        <- Reads/writes app.properties config file
    |   |   |
    |   |   +-- model/
    |   |   |   +-- LogEntry.java             <- One parsed log line (immutable)
    |   |   |   +-- Chunk.java                <- 64MB byte buffer + file position metadata
    |   |   |   +-- FileMetadata.java         <- File name, size, format, encoding info
    |   |   |   +-- StatisticsReport.java     <- Final analysis results (counts, timing)
    |   |   |
    |   |   +-- engine/
    |   |       |
    |   |       +-- memory/
    |   |       |   +-- MemoryMappedFileReader.java  <- NIO file mapping, emits Chunks
    |   |       |   +-- ChunkReader.java             <- Scans a Chunk byte-by-byte for newlines
    |   |       |
    |   |       +-- concurrency/
    |   |       |   +-- ProducerConsumerPipeline.java <- Thread pools + BlockingQueue management
    |   |       |
    |   |       +-- parser/
    |   |       |   +-- LogParser.java               <- Interface all parsers implement
    |   |       |   +-- ParserFactory.java            <- Auto-detects format, returns right parser
    |   |       |   +-- GenericLogParser.java         <- Parses plain text / unknown format logs
    |   |       |   +-- Log4jLogParser.java           <- Parses Log4j / Logback / Spring Boot logs
    |   |       |   +-- ApacheLogParser.java          <- Parses Apache Combined / Nginx access logs
    |   |       |
    |   |       +-- statistics/
    |   |       |   +-- StatisticsCollector.java      <- Thread-safe counters (AtomicLong)
    |   |       |   +-- PerformanceMonitor.java       <- Samples throughput every 500ms
    |   |       |
    |   |       +-- search/
    |   |       |   +-- SearchEngine.java             <- Interface for all search strategies
    |   |       |   +-- AbstractSearchEngine.java     <- Shared filtering logic (Template Method)
    |   |       |   +-- KeywordSearchEngine.java      <- Simple substring / contains search
    |   |       |   +-- RegexSearchEngine.java        <- Full Java regex pattern search
    |   |       |
    |   |       +-- export/
    |   |           +-- Exporter.java                 <- Interface all exporters implement
    |   |           +-- CsvExporter.java              <- Exports to .csv (Apache Commons CSV)
    |   |           +-- JsonExporter.java             <- Exports to .json (Jackson streaming)
    |   |           +-- PdfExporter.java              <- Exports to .pdf (Apache PDFBox)
    |   |
    |   +-- resources/
    |       +-- fxml/
    |       |   +-- MainView.fxml             <- UI layout (edit to redesign the window)
    |       +-- css/
    |       |   +-- dark-theme.css            <- Application dark theme styling
    |       +-- images/
    |       |   +-- omnilog-icon.png          <- Application taskbar icon
    |       +-- logback.xml                   <- Internal application logging configuration
    |
    +-- test/                                 <- Unit test source code
        +-- java/com/omnilog/
            +-- engine/export/
            |   +-- CsvExporterTest.java
            +-- engine/memory/
            |   +-- ChunkReaderTest.java
            |   +-- MemoryMappedFileReaderTest.java
            +-- engine/parser/
            |   +-- LogParserTest.java
            +-- engine/search/
            |   +-- SearchEngineTest.java
            +-- engine/statistics/
                +-- StatisticsCollectorTest.java
```

---

## 🏗 Architecture

LogCloud Studio is built with **Clean Architecture** — each layer only depends on the layer below it.

```
+==========================================================+
|              PRESENTATION LAYER (UI)                     |
|  MainView.fxml  .  dark-theme.css  .  JavaFX Scene       |
|  Buttons, table, progress bar, stats cards               |
+==========================+===============================+
                           |
+==========================v===============================+
|             CONTROLLER LAYER (MVC)                       |
|  DashboardController.java                                |
|  Handles all @FXML action events                         |
|  Calls AnalysisService — never touches engine directly   |
+==========================+===============================+
                           |
+==========================v===============================+
|           APPLICATION SERVICE LAYER                      |
|  AnalysisService.java                                    |
|  Orchestrates the full analysis pipeline                 |
+==========================+===============================+
                           |
+==========================v===============================+
|               CORE ENGINE LAYER                          |
|                                                          |
|  [1] MemoryMappedFileReader (Java NIO)                   |
|      Maps 64MB sections of the file to virtual memory    |
|      Output: Chunk(ByteBuffer, offset, length)           |
|                          |                               |
|                    puts into                             |
|                          |                               |
|  [2] LinkedBlockingQueue<Chunk> (capacity: 200)          |
|      Natural backpressure — producers pause when full    |
|                          |                               |
|                    taken by                              |
|                          |                               |
|  [3] Consumer Thread Pool (CPU-bound parsing)            |
|      Each thread: ChunkReader -> LogParser               |
|      Output: List<LogEntry> per chunk                    |
|                          |                               |
|                    feeds into                            |
|                          |                               |
|  [4] StatisticsCollector (thread-safe)                   |
|      AtomicLong counters for errors, warns, total lines  |
|      PerformanceMonitor samples throughput every 500ms   |
+==========================================================+
```

### Why Producer-Consumer?

The most critical design decision is the **Producer-Consumer pattern**:

- **Producer threads** — responsible only for reading bytes from disk (I/O-bound work)
- **Consumer threads** — responsible only for parsing bytes into LogEntry objects (CPU-bound work)
- A **BlockingQueue** sits between them — acts as a buffer and natural backpressure valve

This means:
- The CPU is **always busy parsing** — never waiting for disk
- The disk I/O is **always streaming** — never waiting for the CPU to catch up
- If consumers are overwhelmed, the BlockingQueue fills up and **producers automatically pause** — no `Thread.sleep()` needed

---

## 🧩 Design Patterns Used

| Pattern | Where Used | Why |
|---------|-----------|-----|
| Producer-Consumer | ProducerConsumerPipeline + LinkedBlockingQueue | Decouples I/O threads from CPU-parsing threads for maximum throughput |
| Strategy | LogParser, SearchEngine, Exporter interfaces | Each format/search/export type is swappable — add a new parser without touching existing code |
| Factory Method | ParserFactory.detectFormat() | Encapsulates the logic of which parser to use — caller does not need to know |
| Builder | LogEntry.Builder, StatisticsReport.Builder | Constructs complex immutable objects step by step |
| Template Method | AbstractSearchEngine.search() | Defines the search skeleton; subclasses override only the match logic |
| Singleton | ConfigManager | Only one configuration instance exists per JVM |
| Poison Pill | Chunk.POISON_PILL | Signals Consumer threads to stop gracefully when all data is consumed |
| Observer | JavaFX ObservableList<LogEntry> bound to TableView | Table auto-updates when the list changes — zero manual refresh code needed |
| MVC | DashboardController + MainView.fxml + AnalysisService | Separates UI, control logic, and business logic into independent layers |

---

## 📖 Supported Log Formats

| Format | Example Line | Parser Class |
|--------|-------------|-------------|
| Generic / Plain Text | `2024-01-15T10:23:45 ERROR [main] com.app.Svc - Connection failed` | GenericLogParser |
| Log4j / Logback / Spring Boot | `2024-01-15 10:23:45,123 [worker-1] WARN  com.app.Svc - Timeout` | Log4jLogParser |
| Apache Combined Log Format | `127.0.0.1 - - [15/Jan/2024:10:23:45 +0000] "GET /api HTTP/1.1" 500 1024` | ApacheLogParser |

### Log Level Color Coding in the Table

| Level | Color | Meaning |
|-------|-------|---------|
| ERROR / FATAL | Red | Critical failures — application may crash or has crashed |
| WARN | Yellow | Non-fatal issues — something needs investigation |
| INFO | Cyan | Normal operational messages — application is working |
| DEBUG | Green | Detailed developer diagnostics — verbose output |
| TRACE | Grey | Extremely fine-grained tracing — most verbose level |

---

## ⚡ Performance Benchmarks

> Tested on: Intel Core i7-10750H, 16GB RAM, NVMe SSD, Windows 11, Java 17, ZGC garbage collector

| File Size | Approximate Lines | Analysis Time | Peak Memory Used |
|-----------|------------------|--------------|-----------------|
| 100 MB | ~1 million | ~1 second | ~512 MB (constant) |
| 1 GB | ~10 million | ~8 seconds | ~512 MB (constant) |
| 10 GB | ~100 million | ~82 seconds | ~512 MB (constant) |
| 50 GB | ~500 million | ~7 minutes | ~512 MB (constant) |

> **Key Point:** Memory stays **constant** at ~512MB regardless of file size.
> This is the Memory-Mapped Streaming Guarantee — the reason LogCloud Studio can handle files bigger than your available RAM.

---

## 🐛 Troubleshooting

| Problem | What Causes It | Solution |
|---------|---------------|---------|
| `java is not recognized` | Java is not installed | Install Java 17 from adoptium.net |
| App window does not appear | JavaFX module path issue | Run `mvn.cmd clean compile` first, then `javafx:run` |
| `Cannot find /fxml/MainView.fxml` | Code not compiled yet | Run `mvn.cmd clean compile` before running |
| Red underlines everywhere in VS Code | Java Language Server not indexed | Press Ctrl+Shift+P → Java: Clean Java Language Server Workspace → Restart |
| BUILD FAILURE during compile | Dependency download failed | Check internet; delete `C:\Users\Jagan\.m2\repository` folder and retry |
| Table is empty after analysis | Wrong log format selected | Change Format dropdown to Generic and try again |
| Analysis seems stuck | Very large file (more than 10 GB) | Wait — it IS processing. Do not close the window. |
| OutOfMemoryError | JVM heap too small | In pom.xml, find `-Xmx2g` and change to `-Xmx4g` for 4GB heap |
| Open File button does nothing | Another dialog open in background | Check the Windows taskbar for a hidden file chooser dialog |

---

## ❓ FAQ

**Q: Is this a web application or a desktop application?**

A: It is a **desktop application**. When you run `mvn javafx:run`, a new native window appears on your Windows desktop. It is NOT a website — it does not run in a browser.

---

**Q: Can I run this on Mac or Linux?**

A: The project is configured for Windows 10/11. With minor Maven configuration adjustments (platform-specific JavaFX classifiers in pom.xml), it can run on macOS and Linux as well.

---

**Q: What happens if my log file is 100GB? Will it crash?**

A: No. The Memory-Mapped NIO engine reads only 64MB at a time. The maximum RAM used stays around 512MB regardless of file size. It will take longer to process, but it will NOT crash.

---

**Q: Can I add my own custom log format?**

A: Yes. Implement the `LogParser` interface in `src/main/java/com/omnilog/engine/parser/`, register it in `ParserFactory`, and add it to the format dropdown in `MainView.fxml`.

---

**Q: Where are exported files saved?**

A: A save dialog appears — you choose the location. By default, it opens in `C:\Users\Jagan\OmniLogExports\`.

---

**Q: How do I change the theme or colors?**

A: Edit `src/main/resources/css/dark-theme.css`. All colors, fonts, and layout styles are controlled here.

---

**Q: Why does the Java package still say com.omnilog if the app is called LogCloud Studio?**

A: The Java package name (`com.omnilog`) is a code-level identifier — renaming it requires a large refactor across all files. The **visible brand name** shown in the UI, title bar, About dialog, and this README is **LogCloud Studio**. The package name does not affect how the app looks or behaves.

---

## 👤 About This Project

**LogCloud Studio** was built as a flagship Java portfolio project to demonstrate enterprise-grade software engineering skills:

- Java NIO and memory-efficient large-file processing
- Multi-threaded concurrent programming (Producer-Consumer, CompletableFuture)
- JavaFX desktop UI development with FXML and CSS theming
- Clean Architecture and SOLID design principles
- 9 enterprise design patterns implemented in one cohesive project
- Comprehensive JUnit 5 + Mockito test suite
- Maven build automation and dependency management
- Real-world problem solving for 50GB+ log file analysis

> *"The code you write today is the interview you give tomorrow."*

---

## 📜 License

JDR MIT License — free to use, modify, and distribute.

---

*LogCloud Studio v1.0.0- JDR · Built with Java 17 · JavaFX · Apache Maven*
