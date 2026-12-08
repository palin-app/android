# Preparing the public source repository

[نسخه فارسی](RELEASING_SOURCE.fa.md)

The official destination is [palin-app/android](https://github.com/palin-app/android). Confirm repository ownership, access and visibility while signed in. An unauthenticated response cannot establish whether the private repository exists.

## Review before publishing

1. Decide what history may leave the development machine. Review commit authors and committer addresses, deleted files, tags, and auxiliary refs as well as the current tree. Git ignores only affect untracked files. When historical metadata or executables cannot be published, prepare a reviewed source snapshot in a separate repository and retain the original local history.
2. Keep the production checkpoint, SMS corpora, backup files, training exports, local diagnostics, and signing files outside the public source. A corpus-derived vocabulary can retain identifying phrases even when it contains no complete phone numbers or links. Confirm the provenance, consent, redistribution terms and privacy review of any proposed model before packaging it. Keep asset notices for the launcher artwork, Vazirmatn and Unicode data.
3. Keep the Apache-2.0 source license unless the rights holders approve a change. Check the rights to publish each bundled asset separately. A source license cannot grant permission to redistribute upstream data or derived weights. [License comparison](https://choosealicense.com/licenses/)
4. Build and run the public-checkout CI without a local model or private inputs. Configure branch protection and private vulnerability reporting on the intended repository. Confirm an authenticated maintainer can access the destination. [Actions permissions](https://docs.github.com/en/actions/reference/security/secure-use) · [Private vulnerability reporting](https://docs.github.com/en/code-security/how-tos/report-and-fix-vulnerabilities/configure-vulnerability-reporting/configure-for-a-repository)

## Connect the reviewed checkout

After review, use `main` for the one branch intended for publication. In that checkout, inspect any existing remote before configuring a new one. Use the plain repository address and authenticate with GitHub CLI, a credential manager or SSH.

```sh
git branch --show-current
git remote -v
git remote add origin https://github.com/palin-app/android.git
git ls-remote --heads --tags origin
```

Run `git remote add` only if `origin` is absent. If the destination already has commits, inspect its default branch and reconcile the histories before any write. When publication is explicitly approved, push only the reviewed branch. Local tool refs and old tags stay local.
