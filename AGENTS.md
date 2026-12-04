# jParser agent instructions

These rules apply to the whole worktree.

## Working process

1. Read `.agents/agents_memory.md` if present and verify its current state against the worktree.
2. Check the request against the relevant source and Gradle declarations. Record the scope, affected files and intended verification in `.agents/agents_memory.md`. For multi-step work, keep a local plan in `.agents/agents_plan.md`.
3. Work within the user's approved scope and preserve unrelated changes. Obtain approval before expanding that scope.
4. Run a build or verification task that exercises the change. Update the recovery note with the outcome, blockers and next step, and refresh the local plan when work completes.

## Project guidance

- `settings.gradle.kts` defines the project structure. Build scripts define tasks and versioning. Keep the supported build instructions in `README.md` aligned with them.
- Edit generators and their declared inputs when generated behavior changes. Keep build outputs under the owning project's `build/` directory.
- Keep local recovery files under `.agents/`. Each worktree has its own recovery state.
