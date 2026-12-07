# speclj

## Toolbox

This project uses [toolbox](https://raw.githubusercontent.com/slagyr/toolbox/main/SKILL.md)
to manage agent components. If `.toolbox/` doesn't exist, fetch the toolbox
SKILL.md from the URL above and follow its instructions. Once bootstrapped:

- **Skills:** Load from `.toolbox/skills/{name}/SKILL.md` when their descriptions match the task at hand.
- **Commands:** When the user invokes a command by name (e.g., "/plan"), read and follow `.toolbox/commands/{name}.md`.

### Skills

- [tdd](https://raw.githubusercontent.com/slagyr/agent-lib/main/skills/tdd/SKILL.md)
- [crap4clj](https://raw.githubusercontent.com/unclebob/crap4clj/master/SKILL.md)
- [clj-mutate](https://raw.githubusercontent.com/slagyr/clj-mutate/master/SKILL.md)
- [speclj-structure-check](https://raw.githubusercontent.com/unclebob/speclj-structure-check/master/.claude/skills/speclj-structure-check/SKILL.md)
- [gherclj](https://raw.githubusercontent.com/slagyr/agent-lib/main/skills/gherclj/SKILL.md)

### Commands

- [plan](https://raw.githubusercontent.com/slagyr/agent-lib/main/commands/plan.md)
- [todo](https://raw.githubusercontent.com/slagyr/agent-lib/main/commands/todo.md)
- [work](https://raw.githubusercontent.com/slagyr/agent-lib/main/commands/work.md)
- [plan-with-features](https://raw.githubusercontent.com/slagyr/agent-lib/main/commands/plan-with-features.md)

## Release process

The full release process lives in [DEPLOY.md](DEPLOY.md). When the user asks
for a release, run all of it yourself, in this order:

1. **Check CI** — the latest `master` run on GitHub is green.
2. **Run `bb spec-all`** — every runtime passes (bb, JVM, cljs, Scittle).
3. **Bump `resources/speclj/VERSION`** to X.Y.Z.
4. **Update `CHANGES.md`** — the `# Unreleased` heading becomes `# X.Y.Z`.
5. **Smoke-test** — `clj -T:build install`, then a scratch project outside the
   repo that runs a few clj and cljs specs against the installed jar.
6. **Commit and push** — "prep for release X.Y.Z".
7. **Deploy** — `clj -T:build deploy` tags X.Y.Z, pushes the tag and uploads
   the jar to Clojars. It needs `CLOJARS_USERNAME` and `CLOJARS_PASSWORD` in
   the environment; if they are missing, stop and say so.
8. **Update the README** — every speclj version string, and the deps.edn
   example's `:git/tag` and `:git/sha` (the short sha of the prep commit).
   Commit "update README with new tag and sha" and push.
9. **Publish docs** — `bin/doc.sh`. It needs `doc/` as a worktree of the
   `gh-pages` branch: `git worktree add doc gh-pages` if it is missing.

Stop and report instead of deploying if any check fails. ClojureCLR is not part
of the release checks (see DEPLOY.md).
