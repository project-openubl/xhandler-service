import type React from "react";
import type { Control, FieldPath, FieldValues } from "react-hook-form";

import { ControlledTextField } from "@app/components/ControlledTextField";
import {
  STORAGE_BACKEND_BY_CLASS,
  type StorageClass,
} from "@app/utils/storageBackends";

interface IStorageSettingsFieldsProps<T extends FieldValues> {
  /** A form whose `storage_settings` hold the backend's settings as text. */
  control: Control<T>;
  storageClass: StorageClass;
  /** Secrets already stored (an edit): empty keeps them, as pulpcore merges the update. */
  secretsSet?: Set<string>;
}

const NO_SECRETS = new Set<string>();

/** The selected backend's settings (pulp-ui-2's storage settings fields), for the domain and migrate forms. */
export const StorageSettingsFields = <
  T extends FieldValues & { storage_settings: Record<string, string> },
>({
  control,
  storageClass,
  secretsSet = NO_SECRETS,
}: IStorageSettingsFieldsProps<T>): React.ReactElement => (
  <>
    {STORAGE_BACKEND_BY_CLASS[storageClass].settingsFields.map((field) => {
      const isStored = !!field.isSecret && secretsSet.has(field.key);
      return (
        <ControlledTextField
          key={field.key}
          control={control}
          name={`storage_settings.${field.key}` as FieldPath<T>}
          label={field.label}
          isRequired={field.required && !isStored}
          type={
            field.isSecret ? "password" : field.isNumber ? "number" : "text"
          }
          autoComplete={field.isSecret ? "new-password" : "off"}
          helperText={
            isStored
              ? "Guardado; solo escritura: déjalo vacío para mantenerlo."
              : field.isSecret
                ? `${field.helperText ?? ""} Solo escritura: no se vuelve a mostrar.`.trim()
                : field.helperText
          }
        />
      );
    })}
  </>
);
