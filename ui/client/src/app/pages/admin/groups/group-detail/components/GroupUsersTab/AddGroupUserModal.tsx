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
import { useGroupUsersAddMutation } from "@app/queries/xhandler/groups";
import { getMutationErrorMessage } from "@app/utils/apiError";

import {
  addGroupUserSchema,
  type IAddGroupUserValues,
} from "./addGroupUserSchema";

interface IAddGroupUserModalProps {
  isOpen: boolean;
  group: GroupView;
  onClose: () => void;
}

/** Adds one user by their exact username, for those who can't list users (`xhandler.change_group`). */
export const AddGroupUserModal: React.FC<IAddGroupUserModalProps> = ({
  isOpen,
  group,
  onClose,
}) => (
  <Modal
    isOpen={isOpen}
    onClose={onClose}
    variant="small"
    aria-labelledby="add-group-user-title"
  >
    {isOpen ? <AddGroupUserForm group={group} onClose={onClose} /> : null}
  </Modal>
);

interface IAddGroupUserFormProps {
  group: GroupView;
  onClose: () => void;
}

const AddGroupUserForm: React.FC<IAddGroupUserFormProps> = ({
  group,
  onClose,
}) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit } = useForm<IAddGroupUserValues>({
    resolver: yupResolver(addGroupUserSchema),
    defaultValues: { username: "" },
    mode: "onTouched",
  });

  // One username: its failure (unknown_user, user_inactive) arrives in the batch result
  const addUser = useGroupUsersAddMutation({
    onSuccess: ({ succeeded }) =>
      succeeded.forEach((username) =>
        addNotification({
          variant: "success",
          title: `Se agregó a ${username} al grupo ${group.name}`,
        }),
      ),
  });

  const onSubmit = ({ username }: IAddGroupUserValues) => {
    clearSubmitError();
    addUser.mutate(
      { groupId: group.id, usernames: [username.trim()] },
      {
        onSuccess: ({ failed }) => {
          if (failed.length === 0) {
            onClose();
            return;
          }
          setSubmitError(
            getMutationErrorMessage({
              error: failed[0].error,
              fallback: `No se pudo agregar a ${failed[0].label}`,
            }),
          );
        },
      },
    );
  };

  return (
    <>
      <ModalHeader
        title="Agregar usuario"
        labelId="add-group-user-title"
        description={`El usuario recibe los roles del grupo ${group.name}.`}
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => void handleSubmit(onSubmit)(event)}
        >
          <FormSubmitError error={submitError} />
          <ControlledTextField
            control={control}
            name="username"
            label="Usuario"
            isRequired
            autoComplete="off"
            helperText="El nombre de usuario exacto; debe haber iniciado sesión al menos una vez."
          />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={addUser.isPending}
          isDisabled={addUser.isPending}
        >
          Agregar
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
