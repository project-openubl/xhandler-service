import type React from "react";
import { useId, useState } from "react";

import {
  Button,
  Form,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@patternfly/react-core";

import type { Domain } from "@app/client/xhandler";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { LabelsEditor } from "@app/components/LabelsEditor";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import { useDomainLabelsMutation } from "@app/queries/xhandler/domains";
import { getMutationErrorMessage } from "@app/utils/apiError";

import { labelChanges } from "./labelChanges";

interface IEditDomainLabelsModalProps {
  domain: Domain;
  onClose: () => void;
}

/**
 * Edits a domain's labels as pulp-ui-2's EditLabelsModal: one `set_label` / `unset_label` per
 * change (`change_domain`). Mount it per open, so the draft starts from the domain's labels.
 */
export const EditDomainLabelsModal: React.FC<IEditDomainLabelsModalProps> = ({
  domain,
  onClose,
}) => {
  const formId = useId();
  const before = domain.labels ?? {};
  const [draft, setDraft] = useState<Record<string, string>>({ ...before });
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const changes = labelChanges({ before, after: draft });
  const isDirty =
    Object.keys(changes.set).length > 0 || changes.unset.length > 0;

  const save = useDomainLabelsMutation({
    onSuccess: (result) => {
      if (result.succeeded.length > 0) {
        addNotification({
          variant: "success",
          title:
            `Se guardaron las etiquetas del dominio ${domain.name ?? ""}`.trim(),
        });
      }
    },
  });

  const onSave = () => {
    clearSubmitError();
    save.mutate(
      { domain: domain.name ?? "", ...changes },
      {
        onSuccess: (result) => {
          if (result.failed.length === 0) {
            onClose();
            return;
          }
          // The first failure's server message says why; the rest went through
          setSubmitError(
            getMutationErrorMessage({
              error: result.failed[0].error,
              fallback: `No se pudo guardar la etiqueta ${result.failed.map((item) => item.label).join(", ")}`,
            }),
          );
        },
      },
    );
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      variant="small"
      aria-labelledby="domain-labels-title"
    >
      <ModalHeader
        title={`Etiquetas del dominio ${domain.name ?? ""}`}
        labelId="domain-labels-title"
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => {
            event.preventDefault();
            onSave();
          }}
        >
          <FormSubmitError error={submitError} />
          <LabelsEditor labels={draft} onChange={setDraft} />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          type="submit"
          form={formId}
          isLoading={save.isPending}
          isDisabled={save.isPending || !isDirty}
        >
          Guardar
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </Modal>
  );
};
