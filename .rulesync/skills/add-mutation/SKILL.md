---
name: add-mutation
description: Use when adding a write (create, update, delete, cancel, an action) against xhandler-service or searchpe in client/src/app/queries — a useMutation hook that owns its invalidation, plus the page wiring for toasts, confirmations and in-form errors.
targets: ["*"]
---

# Add a mutation

Read `.rulesync/rules/toastr.md`, `component-boundaries.md`, `forms.md` and the backend rule
(`xhandler-api.md` / `searchpe-api.md`) first.

## Steps

1. **Find the operation** and its declared responses (`201`, `202 {task}`, `204`, …); the
   generated function gives the body type.
2. **Hook** in `queries/<backend>/<family>.ts`, next to the reads it invalidates:

```ts
/** `PATCH …/tasks/{id}/ {state: canceled}`: answers the task, now `canceling` or `canceled`. */
export const useTaskCancelMutation = (
  options?: IMutationCallbacks<Task, Task, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<Task, XhandlerAxiosError, Task>({
    mutationFn: async (task) =>
      (
        await cancelTask({
          path: { domain, taskId: taskIdOf(task) },
          body: { state: "canceled" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, task) => {
      await queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, task);
    },
    onError: options?.onError,
  });
};
```

- Invalidation is inside the hook, computed from the key factory and the variables; no
  `invalidateKey` parameter.
- No toast text in the hook.
- xhandler creates send an `Idempotency-Key` header (`headers: { "Idempotency-Key": key }`)
  with one key per submission, reused on retry.
- A write that starts a task answers `202 {task}` (`AsyncOperationResponse`): type the hook with
  it and let the page report it with `useTaskReporter().reportStarted({ response, title })`.

3. **Page wiring** — hook-level callbacks raise the Spanish toasts; call-level `onSuccess`
   closes the dialog:

```tsx
const cancelTask = useTaskCancelMutation({
  onSuccess: (task) => addNotification({ variant: "info", title: `Se solicitó cancelar la tarea ${task.name}` }),
  onError: (err) =>
    addNotification({ variant: "danger", ...getMutationErrorMessage({ error: err, fallback: "No se pudo cancelar la tarea" }) }),
});

<ConfirmActionModal
  isOpen={cancelTarget !== null}
  confirmVariant="primary"
  isConfirming={cancelTask.isPending}
  onConfirm={() => cancelTarget && cancelTask.mutate(cancelTarget, { onSuccess: () => setCancelTarget(null) })}
  onCancel={() => setCancelTarget(null)}
  …
/>
```

4. **Gate** the action with `disabledProps` from `useDomainPermissions()` (the endpoint's permission) / `useGlobalPermissions()` / `useSearchpePermissions()`.
5. **Forms**: a modal or page form shows the failure in `FormSubmitError` instead of a toast.
6. **Test** the gating and any helper in Vitest; the round-trip in the surface's e2e spec.
