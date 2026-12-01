import { useForm, type UseFormReturn } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";

import type {
  CreateDomainWritable,
  Domain,
  PatchDomainWritable,
  StorageSettingsWritable,
} from "@app/client/xhandler";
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
  type IStorageSettingsValues,
} from "@app/utils/domainSchema";

/** The form's values for a domain (its keys are write-only: they start empty). */
export const toDomainFormValues = (domain?: Domain): IDomainFormValues => ({
  name: domain?.name ?? "",
  description: domain?.description ?? "",
  labels: { ...domain?.labels },
  storage_class: domain?.storage_class === "s3" ? "s3" : "default",
  storage_settings: {
    endpoint: domain?.storage_settings?.endpoint ?? "",
    bucket: domain?.storage_settings?.bucket ?? "",
    region: domain?.storage_settings?.region ?? "",
    access_key: "",
    secret_key: "",
  },
  redirect_to_object_storage: domain?.redirect_to_object_storage ?? true,
});

/** The S3 settings to send: what was typed, the keys only when given. */
export const toStorageSettings = (
  settings: IStorageSettingsValues,
): StorageSettingsWritable => ({
  endpoint: settings.endpoint.trim(),
  bucket: settings.bucket.trim(),
  region: settings.region.trim() || undefined,
  access_key: settings.access_key.trim() || undefined,
  secret_key: settings.secret_key.trim() || undefined,
});

export const toCreateBody = (
  values: IDomainFormValues,
): CreateDomainWritable => ({
  name: values.name.trim(),
  description: values.description.trim() || undefined,
  labels: values.labels,
  storage_class: values.storage_class,
  storage_settings:
    values.storage_class === "s3"
      ? toStorageSettings(values.storage_settings)
      : undefined,
  redirect_to_object_storage: values.redirect_to_object_storage,
});

const sameLabels = (a: Record<string, string>, b: Record<string, string>) =>
  Object.keys(a).length === Object.keys(b).length &&
  Object.entries(a).every(([key, value]) => b[key] === value);

/**
 * The PATCH body: only what changed. Storage goes only when its fields changed, and then whole
 * (the API replaces it, keys included), as pulpcore's update replaces storage_settings.
 */
export const toPatchBody = ({
  values,
  initial,
}: {
  values: IDomainFormValues;
  initial: IDomainFormValues;
}): PatchDomainWritable => {
  const body: PatchDomainWritable = {};
  const name = values.name.trim();
  if (name !== initial.name) body.name = name;
  const description = values.description.trim();
  if (description !== initial.description) body.description = description;
  if (!sameLabels(values.labels, initial.labels)) body.labels = values.labels;
  const storageChanged =
    values.storage_class !== initial.storage_class ||
    (values.storage_class === "s3" &&
      (
        Object.keys(values.storage_settings) as (keyof IStorageSettingsValues)[]
      ).some(
        (field) =>
          values.storage_settings[field].trim() !==
          initial.storage_settings[field],
      ));
  if (storageChanged) {
    body.storage_class = values.storage_class;
    if (values.storage_class === "s3") {
      body.storage_settings = toStorageSettings(values.storage_settings);
    }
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
    const nameErrors = getApiFieldErrors(error).name;
    if (nameErrors) {
      form.setError("name", { message: nameErrors.join(" ") });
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
          data.name && data.name !== previous
            ? `El dominio ahora se llama ${data.name}`
            : `Se guardaron los cambios del dominio ${data.name ?? ""}`.trim(),
      }),
    onError: (error) => onError(error, "No se pudo guardar el dominio"),
  });

  const onSubmit = form.handleSubmit((values) => {
    clearSubmitError();
    if (isCreate) {
      create.mutate(toCreateBody(values), { onSuccess: onSaved });
      return;
    }
    const body = toPatchBody({ values, initial });
    if (Object.keys(body).length === 0) {
      onSaved(domain);
      return;
    }
    update.mutate({ domain: domain.name ?? "", body }, { onSuccess: onSaved });
  });

  return {
    form,
    isCreate,
    onSubmit: () => void onSubmit(),
    isSubmitting: create.isPending || update.isPending,
    submitError,
  };
};
