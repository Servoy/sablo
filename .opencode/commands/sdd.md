---
description: Run the Spec-Driven Development pipeline (Jira -> triage -> spec -> code -> review -> tests) for the Sablo library repo.
agent: build
---

Run the full Spec-Driven Development pipeline for this repository.

This repo is the **Sablo** core library (websocket transport and web component/service property model under the
Servoy NGClient). The Java side is a Maven build whose tests run with plain surefire on the classpath, so load and
follow the **sdd-java-plain** skill (do NOT use the `skill` tool, this skill is hidden from the model: read `<skills-dir>/sdd-java-plain/SKILL.md` with the `read` tool, where `<skills-dir>` is the entry of `skills` in `~/.config/opencode/opencode.json` that contains `sdd-java-plain/SKILL.md`; relative paths inside the skill resolve against that file's directory). That skill is the orchestrator; it defines every phase
and the human approval gates.

As the skill's `PROJECT_CONTEXT`, read the repository-local file
`.opencode/sdd/project-context.md` (relative to the current working directory) with the
`read` tool. Pass its full contents into every phase subagent — the phase subagents start
with fresh context and cannot see the repo otherwise. If that file is missing, tell the user
this repo has not been onboarded to SDD and stop.

User input (Jira issue key/URL, optionally followed by extra context): $ARGUMENTS
