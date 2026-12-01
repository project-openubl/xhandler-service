import type React from "react";
import { useId } from "react";
import { useController } from "react-hook-form";

import {
  Button,
  Checkbox,
  Form,
  FormGroup,
  FormHelperText,
  FormSelect,
  FormSelectOption,
  HelperText,
  HelperTextItem,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@patternfly/react-core";

import type { Domain } from "@app/client/xhandler";
import { ControlledTextField } from "@app/components/ControlledTextField";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { LabelsEditor } from "@app/components/LabelsEditor";
import { StorageSettingsFields } from "@app/components/StorageSettingsFields";
import { DOMAIN_NAME_HELPER } from "@app/utils/domainSchema";
import {
  hiddenFieldsSet,
  isStorageClass,
  STORAGE_BACKENDS,
} from "@app/utils/storageBackends";

import { useDomainForm } from "./useDomainForm";

interface IDomainModalProps {
  isOpen: boolean;
  /** The domain to edit; none creates one. */
  domain?: Domain;
  onClose: () => void;
  /** After a save, with the domain as it ended (a rename carries its new name). */
  onSaved?: (domain: Domain) => void;
}

/**
 * Creates a domain (`xhandler.add_domain`) or edits one (`xhandler.change_domain`), as
 * pulp-ui-2's DomainModal: name, description, labels, storage and the download redirect.
 */
export const DomainModal: React.FC<IDomainModalProps> = ({
  isOpen,
  domain,
  onClose,
  onSaved,
}) => (
  <Modal
    isOpen={isOpen}
    onClose={onClose}
    variant="medium"
    aria-labelledby="domain-modal-title"
  >
    {/* Mounted only while open, so every open starts from the domain as it is. */}
    {isOpen ? (
      <DomainForm
        domain={domain}
        onClose={onClose}
        onSaved={(saved) => {
          onClose();
          onSaved?.(saved);
        }}
      />
    ) : null}
  </Modal>
);

interface IDomainFormProps {
  domain?: Domain;
  onClose: () => void;
  onSaved: (domain: Domain) => void;
}

const DomainForm: React.FC<IDomainFormProps> = ({
  domain,
  onClose,
  onSaved,
}) => {
  const formId = useId();
  const storageClassId = useId();
  const { form, isCreate, onSubmit, isSubmitting, submitError } = useDomainForm(
    { domain, onSaved },
  );
  const { control, watch } = form;
  const storageClass = watch("storage_class");
  const labels = useController({ control, name: "xh_labels" });
  const storage = useController({ control, name: "storage_class" });
  const redirect = useController({
    control,
    name: "redirect_to_object_storage",
  });

  return (
    <>
      <ModalHeader
        title={
          isCreate ? "Nuevo dominio" : `Editar el dominio ${domain?.name ?? ""}`
        }
        labelId="domain-modal-title"
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => {
            event.preventDefault();
            onSubmit();
          }}
        >
          <FormSubmitError error={submitError} />
          <ControlledTextField
            control={control}
            name="name"
            label="Nombre"
            isRequired
            autoComplete="off"
            helperText={
              isCreate
                ? `${DOMAIN_NAME_HELPER} Te vuelves su propietario (xhandler.domain_owner).`
                : `${DOMAIN_NAME_HELPER} Si lo cambias, cambian las direcciones del dominio: los enlaces con el nombre anterior dejan de funcionar.`
            }
          />
          <ControlledTextField
            control={control}
            name="description"
            label="Descripción"
            helperText="Opcional."
          />
          <LabelsEditor
            labels={labels.field.value}
            onChange={labels.field.onChange}
          />
          <FormGroup label="Almacenamiento" isRequired fieldId={storageClassId}>
            <FormSelect
              id={storageClassId}
              value={storage.field.value}
              onChange={(_event, value) => {
                if (!isStorageClass(value)) return;
                // Typed settings stay; only the selected backend's go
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
            <FormHelperText>
              <HelperText>
                <HelperTextItem>
                  {isCreate
                    ? "Dónde se guardan los archivos del dominio (XML, CDR, PDF, reportes)."
                    : "Cambiarlo aquí no mueve los archivos que ya tiene: para moverlos, usa Migrar almacenamiento en Dominios."}
                </HelperTextItem>
              </HelperText>
            </FormHelperText>
          </FormGroup>
          <StorageSettingsFields
            control={control}
            storageClass={storageClass}
            secretsSet={
              !isCreate && storageClass === domain?.storage_class
                ? hiddenFieldsSet(
                    domain?.storage_settings as
                      Record<string, unknown> | undefined,
                  )
                : undefined
            }
          />
          <Checkbox
            id={`${formId}-redirect`}
            label="Descargar directamente del almacenamiento de objetos"
            description="Con S3 o Azure, las descargas redirigen a un enlace temporal en vez de pasar por la plataforma."
            isChecked={redirect.field.value}
            onChange={(_event, checked) => redirect.field.onChange(checked)}
          />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          type="submit"
          form={formId}
          isLoading={isSubmitting}
          isDisabled={isSubmitting}
        >
          {isCreate ? "Crear" : "Guardar"}
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
