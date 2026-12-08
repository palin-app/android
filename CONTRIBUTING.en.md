<a name="top"></a>

<div align="center">
  <p><strong>English</strong> · <a href="CONTRIBUTING.md" lang="fa" dir="rtl">فارسی</a></p>
  <h1>🤝 Contributing to PALIN</h1>
  <p><strong>Let's make SMS better, together.</strong></p>
  <p>An idea, a bug report, or even a small change can make PALIN better for everyone. 💙</p>
  <p>
    <a href="https://github.com/palin-app/android/issues"><img src="https://img.shields.io/badge/Report%20a%20bug-GitHub-3159B7?style=for-the-badge&amp;logo=github&amp;logoColor=white" alt="Report a bug on GitHub"></a>
    <a href="https://t.me/mmdrezaFL"><img src="https://img.shields.io/badge/Telegram-Contact-229ED9?style=for-the-badge&amp;logo=telegram&amp;logoColor=white" alt="Contact on Telegram"></a>
    <a href="https://x.com/Mmdrezafl"><img src="https://img.shields.io/badge/X-Connect-111827?style=for-the-badge&amp;logo=x&amp;logoColor=white" alt="Connect on X"></a>
  </p>
  <p><a href="README.en.md">About PALIN</a> · <a href="docs/DEVELOPMENT.md">Development guide</a> · <a href="AGENTS.md">Project instructions</a></p>
  <p><strong><a href="#ways">Ways to help</a> · <a href="#report">Report a bug</a> · <a href="#ai">AI &amp; spam detection</a> · <a href="#development">Development</a> · <a href="#checklist">PR checklist</a> · <a href="#privacy">Privacy</a> · <a href="#contact">Contact</a></strong></p>
</div>

---

## 👋 Welcome!

PALIN is an open-source SMS app built with Persian-speaking users, smart spam detection, and privacy in mind. You don't have to be a developer to help. If you use PALIN, your experience and feedback matter too.

Feel free to write reports, suggestions, and explanations in English or Persian. Just be clear about what's going wrong or what you'd like to improve.

<a name="ways"></a>

## ✨ How can you help?

<table>
  <tr>
    <td width="50%" valign="top"><strong>🐛 Report bugs</strong><br>If something doesn't work as expected, help us find and fix it.</td>
    <td width="50%" valign="top"><strong>💡 Suggest features</strong><br>Have an idea for a simpler or better SMS experience? Share it with us.</td>
  </tr>
  <tr>
    <td valign="top"><strong>🧠 Improve spam detection</strong><br>Help identify classification mistakes using synthetic examples.</td>
    <td valign="top"><strong>🎨 Design and UX</strong><br>Help improve the app's appearance, accessibility, and ease of use.</td>
  </tr>
  <tr>
    <td valign="top"><strong>💻 Contribute code</strong><br>Fix bugs, improve performance, or work on a focused feature.</td>
    <td valign="top"><strong>📚 Documentation and translation</strong><br>Improve guides, Persian and English copy, and technical documentation.</td>
  </tr>
</table>

<a name="report"></a>

## 🐛 Reporting bugs and suggesting features

Start by checking the existing [Issues](https://github.com/palin-app/android/issues). Someone may have already reported the same thing. If it's new, open an issue and include:

- **Summary:** What's the problem or feature idea?
- **Current behavior:** What happens right now?
- **Expected behavior:** What should happen instead?
- **Steps to reproduce:** How can we reproduce the problem?
- **Test environment:** PALIN version, Android version, and device or emulator model.
- **Optional evidence:** Sanitized screenshots or fully synthetic examples, with no personal information.

For feature requests, explain what problem the idea would solve for users. You don't need to have a technical solution figured out.

[📝 Open a new GitHub issue](https://github.com/palin-app/android/issues/new)

<a name="ai"></a>

## 🧠 Helping improve PALIN AI

One of PALIN's main goals is to separate promotional messages from important and service-related messages. But classification isn't perfect, and a small change to the model or rules can affect other messages too.

If you're reporting a classification error or changing the spam rules, include these four things:

1. A short, synthetic message with no real personal information.
2. How PALIN currently handles that example.
3. The expected classification and why.
4. A similar example that should stay in the inbox, so we can check that the proposed fix doesn't harm important messages.

### 📝 Example report

| Synthetic SMS | Expected behavior |
| --- | --- |
| Tonight only: get 50% off your purchase! | Move to spam |
| Your purchase has been successfully placed. | Keep in the inbox |

These messages illustrate how to report a problem. They aren't actual PALIN test results. Include the behavior you really observed in your own report.

**Protecting important messages comes first.** A good fix shouldn't correctly classify one promotional message at the cost of incorrectly archiving banking messages, login codes, or service notifications. Before sharing model weights or training data, document the results of a license and privacy review.

<a name="development"></a>

## 🛠️ Want to contribute code?

Before making any changes, read the [project instructions (AGENTS.md)](AGENTS.md) and the [development guide](docs/DEVELOPMENT.md) to understand the project structure, build process, and testing workflow.

1. Fork the repository and clone your fork locally.
2. Create a separate branch for your change and discuss it in an issue if needed.
3. Keep your change focused on the issue at hand. Avoid unrelated edits.
4. Build the project using the **Gradle Wrapper** and the commands in the development guide.
5. Run the relevant checks. For SMS testing, use synthetic messages and a dedicated test emulator.
6. Write your commit messages in English using [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).
7. Open a [pull request](https://github.com/palin-app/android/pulls) explaining what changed, why it changed, and how you verified it.

### 📱 What needs to stay compatible?

- Android 7.0 and newer, including compatibility with existing user data.
- Persian and English, including both right-to-left and left-to-right layouts (RTL/LTR).
- UI accessibility, user privacy, and local message processing.

### 💬 Example commit messages

```text
fix: improve spam message classification
feat: add conversation search option
refactor: simplify message loading
docs: improve installation guide
```

These are examples of the format, not a list of changes made to PALIN. Your commit message should describe your actual change.

## 🧪 Testing and reporting results

Reviewing code, successfully building the project, and verifying behavior in a running app are different things. In your pull request, clearly explain which of these you completed:

- **Code review:** Which parts of the code did you inspect or review?
- **Build and automated tests:** Which commands did you run, and what were the results?
- **Runtime testing:** What behavior did you observe on a dedicated test emulator? Include the Android version and test environment.
- **Unverified items:** What couldn't you test or confirm?

If you couldn't test something, just say it wasn't tested. Don't report an unverified result as a successful test.

<a name="checklist"></a>

## ✅ Pull request checklist

- [ ] I've read the project instructions and development guide.
- [ ] My change is clear and focused on the purpose of this PR.
- [ ] I've considered Android 7.0 support, existing data, Persian and English, RTL/LTR, and accessibility.
- [ ] I've used only synthetic data for SMS testing.
- [ ] I've reported code review, build checks, and runtime testing separately, including any limitations.
- [ ] For spam detection changes, I've included an expected example and a similar message that should stay in the inbox (where applicable).
- [ ] No private data, signing files, or local configuration has been committed.
- [ ] My commit messages are in English and follow Conventional Commits.

<a name="privacy"></a>

## 🔐 Privacy and security reporting

SMS messages contain sensitive information. Please don't publish any of the following in issues, pull requests, commits, or repository files:

- Real SMS messages, SMS backups, login codes, or one-time passwords.
- Phone numbers, contact names, carrier records, or private reports.
- Signing keys, signed files, passwords, access tokens, or private/local configuration.
- Private training data or model weights without a license and privacy review.

Use fully synthetic data instead, and review and sanitize any screenshots or technical reports before sharing them.

**If you discover a security vulnerability, don't publish the details publicly.** Use GitHub's private security reporting feature if it's available for the repository. Otherwise, contact the project maintainer to arrange an appropriate private reporting channel. Don't send sensitive information directly through social messaging platforms.

<a name="contact"></a>

## 💬 Get in touch

Have a question about contributing, an idea to discuss, or something you'd like to coordinate before getting started? You can reach the project maintainer here:

- **GitHub:** [Project Issues](https://github.com/palin-app/android/issues) — for bugs and public suggestions.
- **Telegram:** [@mmdrezaFL](https://t.me/mmdrezaFL)
- **X (Twitter):** [@Mmdrezafl](https://x.com/Mmdrezafl)

GitHub is the preferred place for public reports so everyone can follow the discussion. Please keep conversations and reviews respectful and constructive.

---

<div align="center">
  <h3>💙 Thanks for helping make PALIN better!</h3>
  <p>Even if you don't have time to contribute code, a good bug report, a useful suggestion, or a ⭐ on GitHub makes a difference.</p>
  <p><strong>PALIN | پالین</strong><br>A cleaner inbox, more private AI, and more control.</p>
  <p><a href="README.en.md">About the project</a> · <a href="https://github.com/palin-app/android">GitHub</a> · <a href="CONTRIBUTING.md" lang="fa" dir="rtl">فارسی</a> · <a href="#top">Back to top</a></p>
</div>
