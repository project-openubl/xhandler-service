import type React from "react";
import { useId } from "react";
import { useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";
import { useNavigate } from "@tanstack/react-router";

import {
  Button,
  Form,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@patternfly/react-core";

import { ControlledTextField } from "@app/components/ControlledTextField";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import { useCreateDomainMutation } from "@app/queries/xhandler/domains";
import { getApiErrorKind, getMutationErrorMessage } from "@app/utils/apiError";
import {
  DOMAIN_NAME_HELPER,
  domainSchema,
  type IDomainValues,
} from "@app/utils/domainSchema";

interface ICreateDomainModalProps {
  isOpen: boolean;
  onClose: () => void;
}

/** Self-service signup: the user creates a domain and becomes its owner (ADR 0011). */
export const CreateDomainModal: React.FC<ICreateDomainModalProps> = ({
  isOpen,
  onClose,
}) => (
  <Modal
    isOpen={isOpen}
    onClose={onClose}
    variant="small"
    aria-labelledby="create-domain-title"
  >
    {/* Mounted only while open, so every open starts with an empty form. */}
    {isOpen ? <CreateDomainForm onClose={onClose} /> : null}
  </Modal>
);

interface ICreateDomainFormProps {
  onClose: () => void;
}

const CreateDomainForm: React.FC<ICreateDomainFormProps> = ({ onClose }) => {
  const formId = useId();
  const navigate = useNavigate();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();

  const { control, handleSubmit, setError } = useForm<IDomainValues>({
    resolver: yupResolver(domainSchema),
    defaultValues: { name: "", description: "" },
    mode: "onTouched",
  });

  const createDomain = useCreateDomainMutation({
    onSuccess: (domain) => {
      addNotification({
        variant: "success",
        title: `Se creó el dominio ${domain.name ?? ""}`.trim(),
      });
      onClose();
      if (domain.name) {
        void navigate({
          to: "/dominios/$domain",
          params: { domain: domain.name },
        });
      }
    },
    onError: (error) => {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo crear el dominio",
      });
      // A taken name is the name field's problem: show it there
      if (getApiErrorKind(error) === "name_taken") {
        setError("name", { message: message.description });
        return;
      }
      setSubmitError(message);
    },
  });

  const onSubmit = (values: IDomainValues) => {
    clearSubmitError();
    createDomain.mutate({
      name: values.name,
      description: values.description || undefined,
    });
  };

  return (
    <>
      <ModalHeader
        title="Nuevo dominio"
        labelId="create-domain-title"
        description="Crea un dominio: serás su propietario (rol xhandler.domain_owner) y sus empresas empezarán en el entorno de pruebas."
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => void handleSubmit(onSubmit)(event)}
        >
          <FormSubmitError error={submitError} />
          <ControlledTextField
            control={control}
            name="name"
            label="Nombre"
            isRequired
            autoComplete="off"
            helperText={DOMAIN_NAME_HELPER}
          />
          <ControlledTextField
            control={control}
            name="description"
            label="Descripción"
            helperText="Opcional: el nombre del dominio o para qué es el dominio."
          />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={createDomain.isPending}
          isDisabled={createDomain.isPending}
        >
          Crear
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
