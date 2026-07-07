# CommitGuard AI CLI — End-to-End Demo Script

This script provides step-by-step instructions to demonstrate all key features of **CommitGuard AI CLI** locally in under 3 minutes.

---

## 1. Setup a Dummy Repository

Open your terminal and run the following commands to create a temporary Git workspace:

```bash
# Create a temporary directory and initialize Git
mkdir commitguard-demo
cd commitguard-demo
git init

# Configure dummy git identity for commit
git config user.name "Demo User"
git config user.email "demo@example.com"

# Create a baseline file
echo "public class Main {}" > Main.java
git add Main.java
git commit -m "initial commit"
```

---

## 2. Stage a Security Leak & Normal Changes

Simulate a developer staging code containing an AWS Access Key and a new feature method:

```bash
# Add a method containing a hardcoded AWS Access Key
cat << 'EOF' > Main.java
public class Main {
    private static final String AWS_KEY = "AKIAIOSFODNN7EXAMPLE"; // staged leak
    
    public void processPayment() {
        System.out.println("Processing payment logic...");
    }
}
EOF

# Stage the file changes
git add Main.java
```

---

## 3. Demo Code Review Command (Static Scan + AI Review)

Run the code review command to see how the CLI detects the secret locally and redacts it before sending it for review.

### Option A: Standard AI Review (requires local Ollama)
```bash
java -jar /path/to/commitguard-ai-cli-1.0.0.jar commit-guard review
```

### Option B: Offline Static Review (No AI, zero-dependency)
If Ollama is not installed or running, pass the `--no-ai` flag to verify the offline static scanner:
```bash
java -jar /path/to/commitguard-ai-cli-1.0.0.jar commit-guard review --no-ai
```

**Expected Console Output:**
```text
=== COMMITGUARD CODE REVIEW ===
Analyzing staged changes...
Files modified: 1 (ignored: 0)
Running local security credentials scan...
⚠ Security scan found 1 potential secret leak(s).
✖ CRITICAL LEAK DETECTED: AWS Access Key ID in Main.java:2
  Masked Value: AKIAIO**********

=== COMMITGUARD ANALYSIS REPORT ===
Summary of Changes:
Static analysis complete. AI code review was skipped via --no-ai flag.

--- ❌ SECRET LEAKS DETECTED (1) ---
Severity: HIGH | Type: AWS Access Key ID
  Location: Main.java:2
  Masked Value: AKIAIO**********
  Recommendation: Do not commit AWS credentials. Use Environment Variables or AWS Vault.
```

---

## 4. Demo AI-Assisted Commit with Dry-Run

Run the commit workflow using the `--dry-run` and `--no-ai` flags. This simulates the entire interaction block without modifying your git log:

```bash
java -jar /path/to/commitguard-ai-cli-1.0.0.jar commit-guard commit --dry-run --no-ai
```

**Expected Interactive Workflow:**
```text
=== COMMITGUARD COMMIT ASSISTANT ===
Running local security credentials scan...
✖ CRITICAL LEAK: AWS Access Key ID in Main.java:2
  Masked Value: AKIAIO**********
High/Critical severity secrets detected! The secret values have been redacted in the LLM prompt for your safety.
Are you sure you want to proceed? (Commit will use redacted diff) [y/N]: y
AI processing disabled. Generating local fallback commit messages...

=== SELECT A COMMIT MESSAGE ===
1. refactor: update Main.java
   Reason: Fallback: refactoring commit based on changed file.

2. feat: update Main.java
   Reason: Fallback: feature commit based on changed file.

3. chore: update Main.java
   Reason: Fallback: maintenance commit based on changed file.

e. Edit commit message manually
q. Quit and abort commit

Select option (q): 1
⚠ Dry-run mode active. Git commit execution skipped.
Would execute: git commit -m "refactor: update Main.java"
```

---

## 5. Demo Config Show

Verify that settings can be displayed in TTY formatting:

```bash
java -jar /path/to/commitguard-ai-cli-1.0.0.jar commit-guard config-show
```

---

## 6. Clean Up

Delete the temporary repository:

```bash
cd ..
rm -rf commitguard-demo
```
