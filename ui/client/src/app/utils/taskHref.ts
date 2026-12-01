/**
 * pulpcore's task hrefs (`{root}{domain}/api/v1/tasks/{id}/`, the `task` of a `202`): the
 * domain and id they name, to read the task through the generated client.
 */
const TASK_HREF = /\/([^/]+)\/api\/v1\/tasks\/([0-9a-f-]{36})\/?$/i;

export const extractTaskDomain = (href: string): string =>
  TASK_HREF.exec(href)?.[1] ?? "";

export const extractTaskId = (href: string): string =>
  TASK_HREF.exec(href)?.[2] ?? "";
