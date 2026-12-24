# 💜 FilzaDB

**A custom database engine built from scratch using Java 21.**

FilzaDB is an experimental database engine project designed to explore database internals, command-line interfaces, and the development of a custom query language called **FSQL (Filza Structured Query Language)**.

The project is being developed from the ground up, with a focus on understanding how database systems work internally.

## ✨ Current Features

- **Interactive CLI:** Custom terminal interface with a purple and lavender theme.
- **FSQL Runtime:** Foundation for a custom query language.
- **Command Processor:** Handles built-in shell commands.
- **System Information:** Displays detailed operating system, architecture, Java runtime, JVM, memory, and environment information.
- **Terminal Controls:** Clear screen and banner commands.
- **Engine Lifecycle:** Database engine initialization and graceful shutdown.

## 🛠️ Technology Stack

| Technology | Purpose |
|---|---|
| Java 21 | Core programming language |
| Maven | Build and dependency management |
| JUnit 5 | Unit testing |
| ANSI Escape Codes | Terminal styling |

## 📋 Requirements

- Java Development Kit (JDK) 21 or later
- Apache Maven
- Windows, Linux, or macOS terminal

## 🚀 Getting Started

### 1. Clone the repository

```bash
git clone https://github.com/Peshimam-Ashar-Mohammed/Filza_SQL.git
cd filzadb
```

### 2. Build and run

Execute these two commands from the project root directory:

**Command 1 — Compile and test:**

```bash
mvn clean package
```

**Command 2 — Launch FilzaDB:**

```bash
java -cp target/classes com.filza.Main
```

## ⌨️ Available Commands

| Command | Description |
|---|---|
| `HELP` | Display available commands |
| `VERSION` | Show version information |
| `STATUS` | Display engine status |
| `ABOUT` | About FilzaDB |
| `SYSINFO` | Display detailed system information |
| `CLEAR` | Clear the terminal |
| `BANNER` | Display the FilzaDB banner |
| `TIME` | Display current system time |
| `EXIT` | Shut down FilzaDB |

## 🏗️ Project Structure

```text
filzadb/
│
├── src/
│   ├── main/
│   │   └── java/
│   │       └── com/
│   │           └── filza/
│   │               ├── Main.java
│   │               ├── cli/
│   │               ├── engine/
│   │               ├── catalog/
│   │               ├── sql/
│   │               │   ├── lexer/
│   │               │   ├── parser/
│   │               │   └── ast/
│   │               ├── execution/
│   │               ├── storage/
│   │               │   ├── page/
│   │               │   └── index/
│   │               ├── transaction/
│   │               ├── history/
│   │               ├── optimizer/
│   │               └── util/
│   └── test/
│
├── data/
├── scripts/
└── pom.xml
```

## 🗺️ Development Roadmap

- [x] Project initialization
- [x] Interactive CLI shell
- [x] Command processor
- [x] Engine initialization and shutdown
- [x] System information command
- [ ] FSQL language specification
- [ ] Lexer implementation
- [ ] Parser and Abstract Syntax Tree
- [ ] Database catalog
- [ ] Custom binary storage engine
- [ ] Query execution engine
- [ ] Indexing
- [ ] Transaction management
- [ ] Query optimization
- [ ] Data history and recovery

## 🎯 Project Goal

The long-term goal is to build a functional database engine with its own query language, storage format, execution engine, and database management capabilities — without relying on an existing database engine.

## 📌 Project Status

**Version:** 0.1.0  
**Status:** Early Development  
**Language:** Java 21  
**Query Language:** FSQL

---

*Built from scratch under the Filza project. 💜*