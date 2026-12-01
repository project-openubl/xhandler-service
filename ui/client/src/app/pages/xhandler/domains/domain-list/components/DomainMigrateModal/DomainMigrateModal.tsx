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
import { useSubmitError } from "@app/hooks/useSubmitError";
import { useTaskReporter } from "@app/hooks/useTaskReporter";
import { useDomainMigrateMutation } from "@app/queries/xhandler/domains";
import { getMutationErrorMessage } from "@app/utils/apiError";
import { type IMigrateValues, migrateSchema } from "@app/utils/domainSchema";
import {
  isStorageClass,
  missingSettings,
  STORAGE_BACKENDS,
} from "@app/utils/storageBackends";

import { toMigrateBody } from "./migrateBody";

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
  const { reportStarted } = useTaskReporter();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const form = useForm<IMigrateValues>({
    resolver: yupResolver(migrateSchema),
    defaultValues: {
      storage_class:
        domain.storage_class === "xhandler.storage.S3"
          ? "xhandler.storage.FileSystem"
          : "xhandler.storage.S3",
      storage_settings: {},
    },
    mode: "onTouched",
  });
  const storage = useController({
    control: form.control,
    name: "storage_class",
  });

  const migrate = useDomainMigrateMutation({
    // Reported once, when the job is accepted (ADR 0007); the list shows it migrating
    onSuccess: (response, { domain: name }) =>
      reportStarted({
        response,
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
    const missing = missingSettings({
      storageClass: values.storage_class,
      values: values.storage_settings,
      set: new Set(),
    });
    if (missing.length > 0) {
      missing.forEach((field) =>
        form.setError(`storage_settings.${field.key}` as never, {
          message: `Ingresa ${field.label.toLowerCase()}`,
        }),
      );
      return;
    }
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
            Una tarea copia todos los archivos del dominio al nuevo
            almacenamiento y luego lo usa; los archivos del anterior no se
            borran. Mientras tanto las demás tareas del dominio esperan.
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
              {STORAGE_BACKENDS.map((backend) => (
                <FormSelectOption
                  key={backend.value}
                  value={backend.value}
                  label={backend.label}
                />
              ))}
            </FormSelect>
          </FormGroup>
          <StorageSettingsFields
            control={form.control}
            storageClass={storage.field.value}
          />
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
