---
name: task-reporting
description: xhandler's background work runs as pulpcore's tasks and is reported from server state: a domain Tareas page with live states, cancel by PATCH for waiting/running tasks, delete of finished ones, one toast linking to the task when a 202 {task} arrives, never toasts from polling; a masthead task drawer follows later.
status: Accepted (superseded in part by 0018)
---

# 0007. How xhandler tasks are reported

## Context

Long xhandler operations (SUNAT sends and checks, reports, exports, SIRE, emails, domain and
company operations) run as **tasks**, pulpcore's model (DESIGN.md §10): a write that starts one
answers `202 {"task": href}` (pulp's OperationPostponedResponse), and the task has a state
(`waiting → running → completed | failed`, `canceling → canceled`, `skipped`), timestamps, an
error (`{description, traceback, error_code}`), the resources it reserved (`shared:` marks a
shared reservation) and the ones it created. pulp-ui-2's task reporting (`useTaskReporter`, its
ADR 0006) applies. searchpe's padrón imports are not tasks: their progress is the version's own
status.

## Rules

- [ ] A write that starts a task reports it once, when its `202` arrives, with a toast that links
      to the task (`useTaskReporter`); no toast is ever raised later by watching a task. A write
      whose operation answers `200` or `202` (an update with nothing to change) reports by status.
- [ ] A task's state on screen is always the server's, refreshed while it can still change, so it
      survives reloads and covers tasks started elsewhere (the API, the ERP, schedules).
- [ ] **Tareas** lists a domain's tasks, newest first, with their state, times and error as
      returned, filterable by state and name (pulp's filters).
- [ ] Waiting and running tasks offer **Cancelar** (`xhandler.change_task`, `PATCH {state:
      canceled}`), with a confirmation; a canceling task shows as such until its worker stops.
      Finished tasks offer **Eliminar** (`xhandler.delete_task`).
- [ ] Every state has a Spanish label; a state the UI doesn't know shows as returned.
- [ ] A flow that must wait for its task (a domain rename follows the domain to its new address)
      polls the task by its href until it ends; others don't wait.
- [ ] A masthead drawer listing the tasks the user started, as pulp-ui-2's, comes later; until
      then the toast's link and Tareas are the way to follow a task.
- [ ] A padrón version's import shows its status on its row, refreshed while it runs; versions
      that are importing can be cancelled and finished ones deleted.

## Consequences

- Users never wait on a spinner for a task they don't need to wait for.
- The UI stays correct when tasks are started outside it, at the cost of polling while
  something runs.
