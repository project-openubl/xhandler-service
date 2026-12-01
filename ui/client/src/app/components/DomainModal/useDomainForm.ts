import { useForm, type UseFormReturn } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";

import type { CreateDomain, Domain, PatchDomain } from "@app/client/xhandler";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useCreateDomainMutation,
  useDomainUpdateMutation,
} from "@app/queries/xhandler/domains";
import {
  getApiFieldErrors,
  getMutationErrorMessage,
  type IMutationErrorMessage,
} from "@app/utils/apiError";
import {
  domainFormSchema,
  type IDomainFormValues,
} from "@app/utils/domainSchema";
import {
  hiddenFieldsSet,
  isStorageClass,
  missingSettings,
  toSettingsBody,
  toSettingsValues,
} from "@app/utils/storageBackends";

/** The form's values for a domain (its secrets are write-only: they start empty). */
export const toDomainFormValues = (domain?: Domain): IDomainFormValues => ({
  name: domain?.name ?? "",
  description: domain?.description ?? "",
  xh_labels: { ...domain?.xh_labels },
  storage_class:
    domain?.storage_class && isStorageClass(domain.storage_class)
      ? domain.storage_class
      : "xhandler.storage.FileSystem",
  storage_settings: toSettingsValues(
    domain?.storage_settings as Record<string, unknown> | undefined,
  ),
  redirect_to_object_storage: domain?.redirect_to_object_storage ?? true,
});

export const toCreateBody = (values: IDomainFormValues): CreateDomain => ({
  name: values.name.trim(),
  description: values.description.trim() || undefined,
  xh_labels: values.xh_labels,
  storage_class: values.storage_class,
  storage_settings: toSettingsBody(
    values.storage_class,
    values.storage_settings,
  ),
  redirect_to_object_storage: values.redirect_to_object_storage,
});

const sameLabels = (a: Record<string, string>, b: Record<string, string>) =>
  Object.keys(a).length === Object.keys(b).length &&
  Object.entries(a).every(([key, value]) => b[key] === value);

/**
 * The PATCH body: only what changed. A new storage class goes with all its settings; the same
 * class sends only the settings that changed (pulpcore merges them over the stored ones, so an
 * empty secret keeps the stored one).
 */
export const toPatchBody = ({
  values,
  initial,
}: {
  values: IDomainFormValues;
  initial: IDomainFormValues;
}): PatchDomain => {
  const body: PatchDomain = {};
  const name = values.name.trim();
  if (name !== initial.name) body.name = name;
  const description = values.description.trim();
  if (description !== initial.description) body.description = description;
  if (!sameLabels(values.xh_labels, initial.xh_labels))
    body.xh_labels = values.xh_labels;
  if (values.storage_class !== initial.storage_class) {
    body.storage_class = values.storage_class;
    body.storage_settings = toSettingsBody(
      values.storage_class,
      values.storage_settings,
    );
  } else {
    const all = toSettingsBody(values.storage_class, values.storage_settings);
    const changed = Object.fromEntries(
      Object.entries(all).filter(
        ([key, value]) =>
          String(value) !== (initial.storage_settings[key] ?? ""),
      ),
    );
    if (Object.keys(changed).length > 0) body.storage_settings = changed;
  }
  if (
    values.redirect_to_object_storage !== initial.redirect_to_object_storage
  ) {
    body.redirect_to_object_storage = values.redirect_to_object_storage;
  }
  return body;
};

interface IUseDomainFormOptions {
  domain?: Domain;
  onSaved: (domain: Domain) => void;
}

interface IUseDomainFormResult {
  form: UseFormReturn<IDomainFormValues>;
  isCreate: boolean;
  onSubmit: () => void;
  isSubmitting: boolean;
  submitError: IMutationErrorMessage | null;
}

/**
 * The domain modal's form, as pulp-ui-2's useDomainForm: create (`add_domain`) or edit
 * (`change_domain`, a PATCH whose job it waits for). Failures show in the form.
 */
export const useDomainForm = ({
  domain,
  onSaved,
}: IUseDomainFormOptions): IUseDomainFormResult => {
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const isCreate = !domain;
  const initial = toDomainFormValues(domain);

  const form = useForm<IDomainFormValues>({
    resolver: yupResolver(domainFormSchema),
    defaultValues: initial,
    mode: "onTouched",
  });

  const onError = (error: unknown, fallback: string) => {
    const message = getMutationErrorMessage({ error, fallback });
    // A taken name is the name field's problem: show it there
    // A field error (pulpcore's 400 `{name: [...]}`, e.g. a taken name) shows on its field
    const fieldErrors = getApiFieldErrors(error);
    if (fieldErrors.name) {
      form.setError("name", { message: fieldErrors.name.join(" ") });
      return;
    }
    setSubmitError(message);
  };

  const create = useCreateDomainMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se creó el dominio ${data.name ?? ""}`.trim(),
      }),
    onError: (error) => onError(error, "No se pudo crear el dominio"),
  });
  const update = useDomainUpdateMutation({
    onSuccess: (data, { domain: previous }) =>
      addNotification({
        variant: "success",
        title:
          data.name && data.name !== previous.name
            ? `El dominio ahora se llama ${data.name}`
            : `Se guardaron los cambios del dominio ${data.name ?? ""}`.trim(),
      }),
    onError: (error) => onError(error, "No se pudo guardar el dominio"),
  });

  const onSubmit = form.handleSubmit((values) => {
    clearSubmitError();
    // The backend's required settings (a secret already stored counts as given on an edit)
    const set =
      !isCreate && values.storage_class === initial.storage_class
        ? hiddenFieldsSet(
            domain?.storage_settings as Record<string, unknown> | undefined,
          )
        : new Set<string>();
    const missing = missingSettings({
      storageClass: values.storage_class,
      values: values.storage_settings,
      set,
    });
    if (missing.length > 0) {
      missing.forEach((field) =>
        form.setError(`storage_settings.${field.key}` as never, {
          message: `Ingresa ${field.label.toLowerCase()}`,
        }),
      );
      return;
    }
    if (isCreate) {
      create.mutate(toCreateBody(values), { onSuccess: onSaved });
      return;
    }
    const body = toPatchBody({ values, initial });
    if (Object.keys(body).length === 0) {
      onSaved(domain);
      return;
    }
    update.mutate({ domain, body }, { onSuccess: onSaved });
  });

  return {
    form,
    isCreate,
    onSubmit: () => void onSubmit(),
    isSubmitting: create.isPending || update.isPending,
    submitError,
  };
};
