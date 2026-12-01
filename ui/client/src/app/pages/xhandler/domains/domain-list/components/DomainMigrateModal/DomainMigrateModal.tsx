import type React from "react";
import { useId } from "react";
import { useController, useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";

import {
  Button,
  Content,
  ContentVariants,
  Form,
  FormGroup,
  FormSelect,
  FormSelectOption,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@patternfly/react-core";

import type { Domain } from "@app/client/xhandler";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { StorageSettingsFields } from "@app/components/StorageSettingsFields";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import { useDomainMigrateMutation } from "@app/queries/xhandler/domains";
import { getMutationErrorMessage } from "@app/utils/apiError";
import {
  type IMigrateValues,
  isStorageClass,
  migrateSchema,
  type StorageClass,
} from "@app/utils/domainSchema";

import { toMigrateBody } from "./migrateBody";

const TARGET_LABELS: Record<StorageClass, string> = {
  s3: "Un bucket S3 propio",
  default: "El almacenamiento de la instalación",
};

interface IDomainMigrateModalProps {
  domain: Domain;
  onClose: () => void;
}

/**
 * Moves a domain's files to another storage, as pulp-ui-2's DomainMigrateModal
 * (`POST …/migrate`, `change_domain`): a job copies them and switches the domain; the old files
 * stay. Mount it per open.
 */
export const DomainMigrateModal: React.FC<IDomainMigrateModalProps> = ({
  domain,
  onClose,
}) => {
  const formId = useId();
  const storageClassId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const form = useForm<IMigrateValues>({
    resolver: yupResolver(migrateSchema),
    defaultValues: {
      storage_class: domain.storage_class === "s3" ? "default" : "s3",
      storage_settings: {
        endpoint: "",
        bucket: "",
        region: "",
        access_key: "",
        secret_key: "",
      },
    },
    mode: "onTouched",
  });
  const storage = useController({
    control: form.control,
    name: "storage_class",
  });

  const migrate = useDomainMigrateMutation({
    // Reported once, when the job is accepted (ADR 0007); the list shows it migrating
    onSuccess: (_job, { domain: name }) =>
      addNotification({
        variant: "info",
        title: `Se inició la migración del almacenamiento del dominio ${name}`,
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo iniciar la migración",
        }),
      ),
  });

  const onSubmit = form.handleSubmit((values) => {
    clearSubmitError();
    migrate.mutate(
      { domain: domain.name ?? "", body: toMigrateBody(values) },
      { onSuccess: onClose },
    );
  });

  return (
    <Modal
      isOpen
      onClose={onClose}
      variant="medium"
      aria-labelledby="domain-migrate-title"
    >
      <ModalHeader
        title={`Migrar el almacenamiento de ${domain.name ?? ""}`}
        labelId="domain-migrate-title"
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => {
            event.preventDefault();
            void onSubmit();
          }}
        >
          <FormSubmitError error={submitError} />
          <Content component={ContentVariants.p}>
            Un trabajo copia todos los archivos del dominio al nuevo
            almacenamiento y luego lo usa; los archivos del anterior no se
            borran. Mientras tanto el dominio sigue funcionando, pero no se
            puede editar ni eliminar.
          </Content>
          <FormGroup
            label="Nuevo almacenamiento"
            isRequired
            fieldId={storageClassId}
          >
            <FormSelect
              id={storageClassId}
              value={storage.field.value}
              onChange={(_event, value) => {
                if (!isStorageClass(value)) return;
                storage.field.onChange(value);
              }}
            >
              {(Object.keys(TARGET_LABELS) as StorageClass[]).map((value) => (
                <FormSelectOption
                  key={value}
                  value={value}
                  label={TARGET_LABELS[value]}
                />
              ))}
            </FormSelect>
          </FormGroup>
          {storage.field.value === "s3" ? (
            <StorageSettingsFields
              control={form.control}
              keysHelper="Opcional: sin claves, el bucket debe permitir el acceso anónimo."
            />
          ) : null}
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          type="submit"
          form={formId}
          isLoading={migrate.isPending}
          isDisabled={migrate.isPending}
        >
          Migrar
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </Modal>
  );
};
