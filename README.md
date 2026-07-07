<p align="center">
  <img src="https://img.shields.io/badge/Security-100%25%20Local-success?style=for-the-badge&logo=shield&logoColor=white" alt="Local Security" />
  <img src="https://img.shields.io/badge/Built%20With-Spring%20Boot%203.4.1-brightgreen?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 3.4.1" />
  <img src="https://img.shields.io/badge/Powered%20By-Ollama%20%2F%20Spring%20AI-blue?style=for-the-badge&logo=ollama&logoColor=white" alt="Ollama / Spring AI" />
</p>

<h1 align="center">🛡️ CommitGuard AI CLI</h1>

<p align="center">
  <strong>A Secure, Local-First Git Assistant for Staged Diff Analysis, Automatic Secret Redaction, and AI-Powered Commit Generation.</strong>
</p>

<p align="center">
  <a href="https://opensource.org/licenses/MIT"><img src="https://img.shields.io/badge/License-MIT-blue.svg?style=flat-square" alt="License" /></a>
  <a href="https://www.oracle.com/java/"><img src="https://img.shields.io/badge/Java-17%20%2F%2021-orange.svg?style=flat-square" alt="Java Version" /></a>
  <a href="https://spring.io/projects/spring-shell"><img src="https://img.shields.io/badge/Spring%20Shell-3.4.1-green.svg?style=flat-square" alt="Spring Shell" /></a>
  <a href="https://spring.io/projects/spring-ai"><img src="https://img.shields.io/badge/Spring%20AI-1.0.0--M1-blue.svg?style=flat-square" alt="Spring AI" /></a>
</p>

---

> [!IMPORTANT]  
> **100% Locally-Run. Zero Cloud Exposure.**  
> CommitGuard scans staged files, redacts sensitive secrets *before* invoking any LLM, and utilizes local models via Ollama. Your proprietary source code and sensitive API credentials **never** leave your machine.

---

## ✨ Core Pillars & Features

CommitGuard AI CLI is a local terminal companion designed to run seamlessly within your Git workflow:

*   🔍 **Staged Diff Analysis** — Automatically intercepts and parses staged modifications file-by-file (`git diff --cached`) while respecting your ignore list (lockfiles, builds, etc.).
*   🛡️ **Pre-LLM Secret Redaction** — Scans diffs for high-risk strings (AWS keys, GitHub tokens, OpenAI keys, private keys, database URLs, and JWTs) and redacts them *prior* to compile-time prompting.
*   🤖 **Local LLM Integration** — Built on Spring AI and optimized for `qwen2.5-coder:1.5b` (or any Ollama chat model of your choice).
*   📝 **Conventional Commit Assistant** — Generates three structured Conventional Commit options. Select, edit, or commit directly from the CLI.
*   ⚠️ **Vulnerability & Code Smell Audits** — Analyzes code quality issues, dividing reports into actionable categories: **Vulnerabilities**, **Code Smells**, and **Refactoring Suggestions**.
*   💡 **Zero-AI Local Fallbacks** — Bypasses Ollama entirely with the `--no-ai` flag for rapid offline credential scans and classic fallback templates.
*   🎮 **Safe Dry-Run Simulations** — Evaluates code patches and reviews command workflows without altering the Git log.

---

## 🏗️ Architecture & Pipeline Flow

CommitGuard's secure, offline pipeline intercepts, parses, sanitizes, and evaluates staged patches:

```text
               Terminal CLI invocation
                          │
                          ▼
              [Spring Shell Controllers]
                          │
                          ▼
              [CommitWorkflowService]
                          │
                          ▼
        ┌─────────────────┴─────────────────┐
        ▼                                   ▼
  [GitService] (ProcessBuilder)     [DiffParserService]
        │                                   │
        └─────────────────┬─────────────────┘
                          ▼
         [SecretScannerService.scanAndRedact()]
                          │
       ┌──────────────────┴──────────────────┐
       ▼ (Unredacted Secrets)                ▼ (Cleaned Patch Output)
 [UI Terminal Reports]             [LlmService] (Spring AI Client)
       │                                     │
       │                                     ▼
       │                             [Local Ollama Model]
       │                                     │
       ▼                                     ▼
 [CLI ANSI Output] ◄───────────────── [AI JSON Response]
```

---

## ⚡ Quick Start

Follow these 3 steps to set up and run CommitGuard locally:

### 1. Start Ollama and Pull the Model
Ensure [Ollama](https://ollama.com) is installed and running, then pull the recommended fast coding model:
```bash
ollama pull qwen2.5-coder:1.5b
```

### 2. Build the Executable JAR
Clone this repository and compile the native package:
```bash
mvn clean package -DskipTests
```

### 3. Create a Terminal Shortcut
For easy usage, add a shell alias in your `~/.bashrc`, `~/.zshrc`, or PowerShell profile:
```bash
# Unix (Linux/macOS)
alias commitguard="java -jar /path/to/commitguard-ai-cli/target/commitguard-ai-cli-1.0.0.jar"

# Windows (PowerShell Profile)
function commitguard { java -jar "D:\CommitGuard AI CLI\target\commitguard-ai-cli-1.0.0.jar" $args }
```

---

## 💻 CLI Commands & Reference

| Command | Description | Useful Flags |
| :--- | :--- | :--- |
| **`commit-guard commit`** | Scans changes, redacts secrets, and prompts you to select/edit Conventional Commits. | `--dry-run`, `--no-ai` |
| **`commit-guard review`** | Performs static code audit & local AI review on staged files or specific commits. | `--commit <hash>`, `--no-ai` |
| **`commit-guard configure`** | Interactive utility to set model names, Ollama URL, and exclude paths. | *None* |
| **`commit-guard config-show`** | Shows active configurations, including model, paths, and server URL. | *None* |

### Command Detail & Usage Examples

#### 🛡️ Commit Assistant
```bash
# Run standard interactive AI commit assistant
commitguard commit-guard commit

# Test credentials scanner offline without writing to the Git log
commitguard commit-guard commit --dry-run --no-ai
```

#### 🔍 Code Audit & Review
```bash
# Review staged changes
commitguard commit-guard review

# Review changes made in a specific commit hash
commitguard commit-guard review --commit abc1234
```

#### ⚙️ Configuration Setup
```bash
# Adjust settings interactively
commitguard commit-guard configure

# Output current configuration values
commitguard commit-guard config-show
```

---

## 📖 Interactive Live Demo

Want to see CommitGuard in action without affecting your current projects? We've prepared a copy-pasteable script to spin up a mock repository, stage an AWS credentials leak, run offline checks, and test the AI prompts in under 3 minutes.

👉 **Step-by-Step Playbook:** [demo/README.md](file:///d:/CommitGuard%20AI%20CLI/demo/README.md)

---

## 🖼️ Terminal Demos

<details>
<summary>📺 Click to expand: Code Review Output Example (<code>commit-guard review</code>)</summary>

```text
$ commitguard commit-guard review

=== COMMITGUARD CODE REVIEW ===
Analyzing staged changes...
Files modified: 1 (ignored: 0)
Running local security credentials scan...
⚠ Security scan found 1 potential secret leak(s).
✖ CRITICAL LEAK: AWS Access Key ID in src/main/resources/Config.properties:12
  Masked Value: AKIAIO**********

Requesting local AI review via Ollama (qwen2.5-coder:1.5b)...

=== COMMITGUARD ANALYSIS REPORT ===
Summary of Changes:
Added client-side checkout controller and integrated payment processing validations.

--- ❌ SECRET LEAKS DETECTED (1) ---
Severity: HIGH | Type: AWS Access Key ID
  Location: src/main/resources/Config.properties:12
  Masked Value: AKIAIO**********
  Recommendation: Do not commit AWS credentials. Use Environment Variables or AWS Vault.

--- ☠ SECURITY VULNERABILITIES (1) ---
Severity: HIGH | SQL Injection Vulnerability
  Location: src/main/java/com/example/PaymentController.java
  Description: User ID is appended directly to sql query strings without parameters.
  Recommendation: Use PreparedStatement parameter binding instead of string concatenation.

--- ⚠ CODE SMELLS (1) ---
Severity: MEDIUM | Long Method Smell
  Location: src/main/java/com/example/PaymentController.java
  Description: processPayment() method is 120 lines and handles both validation and DB writes.
  Recommendation: Extract validation logic into a private helper or utility class.
```
</details>

<details>
<summary>📺 Click to expand: Commit Helper Output Example (<code>commit-guard commit</code>)</summary>

```text
$ commitguard commit-guard commit --dry-run --no-ai

=== COMMITGUARD COMMIT ASSISTANT ===
Running local security credentials scan...
No secret leaks detected. Excellent work!
AI processing disabled. Generating local fallback commit messages...

=== SELECT A COMMIT MESSAGE ===
1. refactor: update PaymentController.java
   Reason: Fallback: refactoring commit based on changed file.

2. feat: update PaymentController.java
   Reason: Fallback: feature commit based on changed file.

3. chore: update PaymentController.java
   Reason: Fallback: maintenance commit based on changed file.

e. Edit commit message manually
q. Quit and abort commit

Select option (q): 1
⚠ Dry-run mode active. Git commit execution skipped.
Would execute: git commit -m "refactor: update PaymentController.java"
```
</details>

---

## 🔒 Security Design Invariant

CommitGuard enforces strict pre-processing to ensure your code and secrets are safe:

1.  **Pre-LLM Redaction** — `SecretScannerService` processes patches *before* compiling LLM prompt templates. Raw secrets are replaced with masked placeholders inside the prompt text.
2.  **Masked-Only Console Outputs** — Matches printed on screen display masked values (e.g. `sk-proj-ab**********`) instead of raw characters. Raw secrets are never stored, logged, or cached.
3.  **Local Network Anchoring** — Connects exclusively to your local Ollama client (default: `localhost`). No internet connection or cloud API calls are made.
4.  **Shell Injection Mitigation** — Git commands execute via Java's `ProcessBuilder` with separate argument lists, bypassing shell execution command-injection vectors.

<details>
<summary>📋 Click to view: Built-in Secret Patterns Detected</summary>

| Secret Type | Example Pattern | Severity |
| :--- | :--- | :--- |
| **AWS Access Key ID** | `AKIAIOSFODNN7EXAMPLE` | HIGH |
| **GitHub Token** | `ghp_...` / `gho_...` | CRITICAL |
| **OpenAI API Key** | `sk-proj-...` | CRITICAL |
| **Stripe Secret Key** | `sk_live_...` | CRITICAL |
| **Private Key Block** | `-----BEGIN RSA PRIVATE KEY-----` | CRITICAL |
| **Database URL** | `postgres://user:pass@host` | CRITICAL |
| **JSON Web Token (JWT)** | `eyJ...` | HIGH |
| **Hardcoded Password** | `password = "abc123"` | HIGH |
| **Generic API Key** | `api_key = "abcd1234"` | HIGH |

</details>

---

## 🛠️ Configuration & Exclusions

Active configurations are stored locally in `~/.commit-guard/config.json`. 

<details>
<summary>⚙️ Click to view: Default Configuration Structure</summary>

```json
{
  "ollamaUrl": "http://localhost:11434",
  "model": "qwen2.5-coder:1.5b",
  "conventionalCommits": true,
  "ignoreFiles": [
    "*.lock",
    "*-lock.json",
    "package-lock.json",
    "pnpm-lock.yaml",
    "yarn.lock",
    "target/**",
    "build/**",
    "dist/**",
    ".idea/**",
    ".vscode/**"
  ]
}
```
</details>

### Environment Variable Overrides
Override configurations dynamically in your active terminal sessions:
```bash
export COMMIT_GUARD_OLLAMA_URL=http://custom-ollama-host:11434
export COMMIT_GUARD_MODEL=llama3.2:3b
```

---

<details>
<summary>📂 Click to view: Repository File Structure</summary>

```text
commitguard-ai-cli/
│
├── pom.xml                   # Maven dependencies and packaging config
├── README.md                 # Open-source showcase guide
├── .gitignore                # Git exclusions
├── .env.example              # Config override reference
│
├── demo/
│   └── README.md             # E2E copy-paste demo playbook
│
└── src/
    ├── main/
    │   ├── java/com/example/commitguard/
    │   │   ├── CommitGuardApplication.java   # App entry point
    │   │   ├── command/
    │   │   │   ├── CommitCommand.java        # commit-guard commit controller
    │   │   │   ├── ReviewCommand.java        # commit-guard review controller
    │   │   │   └── ConfigCommand.java        # config display/setup controller
    │   │   ├── config/
    │   │   │   ├── AppProperties.java        # Bound property classes
    │   │   │   └── CommitGuardConfig.java    # Config Object Mappers
    │   │   ├── model/
    │   │   │   ├── AppConfig.java            # Config structures
    │   │   │   ├── FileDiff.java             # Individual file patches
    │   │   │   ├── DiffSummary.java          # Aggregated change details
    │   │   │   ├── SecretFinding.java        # Redacted secret matches
    │   │   │   ├── SecretScanResult.java     # scanAndRedact tuple record
    │   │   │   └── ReviewReport.java         # AI review category arrays
    │   │   ├── service/
    │   │   │   ├── GitService.java           # Process execution wrapper
    │   │   │   ├── DiffParserService.java    # Diff parser & ignore filterer
    │   │   │   ├── SecretScannerService.java # Regex scanning and redactions
    │   │   │   ├── LlmService.java           # Spring AI Ollama connector
    │   │   │   └── CommitWorkflowService.java# Core orchestration workflow
    │   │   └── ui/
    │   │       └── TerminalUiHelper.java     # ANSI console helper and TTY checks
    │   └── resources/
    │       ├── application.properties        # App properties & logging locations
    │       └── prompts/
    │           ├── commit-message-prompt.st  # Commit prompt instructions
    │           └── review-prompt.st          # Review prompt instructions
    │
    └── test/java/com/example/commitguard/
        ├── CommitGuardApplicationTest.java   # Boot runner smoke checks
        ├── CommitWorkflowServiceTest.java    # Orchestration mock testing
        ├── DiffParserServiceTest.java         # Path matcher tests
        ├── SecretScannerServiceTest.java      # AWS, OpenAI, GitHub matching tests
        └── LlmServiceTest.java                # JSON array fallbacks tests
```
</details>

---

## 🧑‍💻 Developer Guide

### Run the Test Suite
All unit tests are hermetic, mock-based, and do not require Ollama:
```bash
mvn clean test
```

### Customizing Prompts
You can adjust the prompt templates and instruction sets by modifying:
*   [commit-message-prompt.st](file:///d:/CommitGuard%20AI%20CLI/src/main/resources/prompts/commit-message-prompt.st)
*   [review-prompt.st](file:///d:/CommitGuard%20AI%20CLI/src/main/resources/prompts/review-prompt.st)

---

## 📄 License

This project is licensed under the MIT License - see the `LICENSE` file for details.
