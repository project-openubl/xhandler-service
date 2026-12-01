import type React from "react";
import type { Control, FieldPath, FieldValues } from "react-hook-form";

import { ControlledTextField } from "@app/components/ControlledTextField";
import type { IStorageSettingsValues } from "@app/utils/domainSchema";

interface IStorageSettingsFieldsProps<T extends FieldValues> {
  /** A form whose `storage_settings` are an S3 bucket's settings. */
  control: Control<T>;
  /** The keys are write-only: on an edit they are retyped or left empty. */
  keysHelper: string;
}

/** An S3 bucket's settings (pulpcore's AmazonS3SettingsSerializer), for the domain and migrate forms. */
export const StorageSettingsFields = <
  T extends FieldValues & { storage_settings: IStorageSettingsValues },
>({
  control,
  keysHelper,
}: IStorageSettingsFieldsProps<T>): React.ReactElement => {
  const name = (field: keyof IStorageSettingsValues) =>
    `storage_settings.${field}` as FieldPath<T>;
  return (
    <>
      <ControlledTextField
        control={control}
        name={name("endpoint")}
        label="URL del servicio S3"
        isRequired
        type="url"
        placeholder="https://s3.us-east-1.amazonaws.com"
        helperText="Una dirección https pública: la plataforma no llama a redes privadas."
      />
      <ControlledTextField
        control={control}
        name={name("bucket")}
        label="Bucket"
        isRequired
        autoComplete="off"
      />
      <ControlledTextField
        control={control}
        name={name("region")}
        label="Región"
        placeholder="us-east-1"
        helperText="Opcional; por omisión us-east-1."
      />
      <ControlledTextField
        control={control}
        name={name("access_key")}
        label="Clave de acceso"
        autoComplete="off"
        helperText={keysHelper}
      />
      <ControlledTextField
        control={control}
        name={name("secret_key")}
        label="Clave secreta"
        type="password"
        autoComplete="new-password"
        helperText={keysHelper}
      />
    </>
  );
};
