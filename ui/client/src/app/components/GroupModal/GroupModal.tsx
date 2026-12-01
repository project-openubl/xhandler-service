import type React from "react";
import { useId } from "react";
import { useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";

import {
  Button,
  Form,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@patternfly/react-core";

import type { GroupView } from "@app/client/xhandler";
import { ControlledTextField } from "@app/components/ControlledTextField";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useGroupCreateMutation,
  useGroupRenameMutation,
} from "@app/queries/xhandler/groups";
import {
  getApiFieldErrors,
  getMutationErrorMessage,
} from "@app/utils/apiError";

import { groupSchema, type IGroupValues } from "./groupSchema";

interface IGroupModalProps {
  isOpen: boolean;
  /** The group to rename; none creates one. */
  group?: GroupView;
  onClose: () => void;
}

/** Creates a group (`xhandler.add_group`) or renames one (`xhandler.change_group`). */
export const GroupModal: React.FC<IGroupModalProps> = ({
  isOpen,
  group,
  onClose,
}) => (
  <Modal
    isOpen={isOpen}
    onClose={onClose}
    variant="small"
    aria-labelledby="group-modal-title"
  >
    {/* Mounted only while open, so every open starts from the group's name. */}
    {isOpen ? <GroupForm group={group} onClose={onClose} /> : null}
  </Modal>
);

interface IGroupFormProps {
  group?: GroupView;
  onClose: () => void;
}

const GroupForm: React.FC<IGroupFormProps> = ({ group, onClose }) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit, setError } = useForm<IGroupValues>({
    resolver: yupResolver(groupSchema),
    defaultValues: { name: group?.name ?? "" },
    mode: "onTouched",
  });

  const onError = (error: unknown) => {
    const message = getMutationErrorMessage({
      error,
      fallback: group
        ? "No se pudo renombrar el grupo"
        : "No se pudo crear el grupo",
    });
    // A field error (pulpcore's 400 `{name: [...]}`, e.g. a taken name) shows on its field
    const nameErrors = getApiFieldErrors(error).name;
    if (nameErrors) {
      setError("name", { message: nameErrors.join(" ") });
      return;
    }
    setSubmitError(message);
  };
  const create = useGroupCreateMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se creó el grupo ${data.name}`,
      }),
    onError,
  });
  const rename = useGroupRenameMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `El grupo ahora se llama ${data.name}`,
      }),
    onError,
  });
  const isPending = create.isPending || rename.isPending;

  const onSubmit = ({ name }: IGroupValues) => {
    clearSubmitError();
    if (group) {
      rename.mutate({ group, name }, { onSuccess: onClose });
    } else {
      create.mutate(name, { onSuccess: onClose });
    }
  };

  return (
    <>
      <ModalHeader
        title={group ? "Renombrar grupo" : "Nuevo grupo"}
        labelId="group-modal-title"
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
          />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={isPending}
          isDisabled={isPending}
        >
          {group ? "Guardar" : "Crear"}
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
