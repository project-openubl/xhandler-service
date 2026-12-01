import type React from "react";
import { useState } from "react";

import {
  ActionGroup,
  Button,
  Card,
  CardBody,
  CardTitle,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Form,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  Stack,
  StackItem,
  TextInput,
} from "@patternfly/react-core";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { GatedButton } from "@app/components/GatedButton";
import { TaskStateLabel } from "@app/components/TaskStateLabel";
import { useNotifications } from "@app/hooks/useNotifications";
import { useTaskReporter } from "@app/hooks/useTaskReporter";
import {
  useAdminCancelJobMutation,
  useAdminJobQuery,
  useAdminPurgeJobsMutation,
} from "@app/queries/xhandler/platformOperations";
import { isTaskCancelable } from "@app/queries/xhandler/tasks";
import { getMutationErrorMessage } from "@app/utils/apiError";

import { isUuid, parseHours } from "../../utils/idInput";
import { LookupError } from "../LookupError";

/** Looks up a task of any domain (its domain and id) to cancel it, and purges a domain's old finished tasks. */
export const JobToolsCard: React.FC = () => {
  const { addNotification } = useNotifications();
  const { reportStarted } = useTaskReporter();
  const [domainInput, setDomainInput] = useState("");
  const [lookup, setLookup] = useState({ domain: "", jobId: "" });
  const [jobInput, setJobInput] = useState("");
  const jobId = lookup.jobId;
  const domain = domainInput.trim();
  const [hoursInput, setHoursInput] = useState("168");
  const [confirm, setConfirm] = useState<"cancel" | "purge" | null>(null);
  const job = useAdminJobQuery({ domain: lookup.domain, jobId });
  const hours = parseHours(hoursInput);

  const cancel = useAdminCancelJobMutation({
    onSuccess: () =>
      addNotification({
        variant: "success",
        title: "Se pidió cancelar la tarea",
      }),
    onError: (error) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: "No se pudo cancelar la tarea",
        }),
      }),
  });
  const purge = useAdminPurgeJobsMutation({
    onSuccess: (data, { domain: purged, olderThanHours }) =>
      reportStarted({
        response: data,
        title: `Se purgan las tareas terminadas de ${purged} de hace más de ${olderThanHours.toLocaleString("es-PE")} horas`,
      }),
    onError: (error) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: "No se pudieron purgar las tareas",
        }),
      }),
  });

  const isJobInputInvalid = jobInput.trim() !== "" && !isUuid(jobInput);
  const cancelBlocked = isTaskCancelable(job.data?.state)
    ? undefined
    : "Solo se cancela una tarea en espera o en ejecución.";

  return (
    <Card>
      <CardTitle component="h2">Tareas</CardTitle>
      <CardBody>
        <Stack hasGutter>
          <StackItem>
            <Form
              onSubmit={(event) => {
                event.preventDefault();
                if (domain && isUuid(jobInput)) {
                  setLookup({ domain, jobId: jobInput.trim() });
                }
              }}
            >
              <FormGroup label="Dominio" fieldId="admin-job-domain">
                <TextInput
                  id="admin-job-domain"
                  value={domainInput}
                  onChange={(_event, value) => setDomainInput(value)}
                />
              </FormGroup>
              <FormGroup
                label="Identificador de la tarea"
                fieldId="admin-job-id"
              >
                <TextInput
                  id="admin-job-id"
                  value={jobInput}
                  onChange={(_event, value) => setJobInput(value)}
                  validated={isJobInputInvalid ? "error" : "default"}
                />
                {isJobInputInvalid ? (
                  <FormHelperText>
                    <HelperText>
                      <HelperTextItem variant="error">
                        El identificador no es válido
                      </HelperTextItem>
                    </HelperText>
                  </FormHelperText>
                ) : null}
              </FormGroup>
              <ActionGroup>
                <Button
                  type="submit"
                  variant="secondary"
                  isDisabled={!domain || !isUuid(jobInput)}
                >
                  Buscar tarea
                </Button>
              </ActionGroup>
            </Form>
          </StackItem>
          {jobId && job.error ? (
            <StackItem>
              <LookupError
                error={getMutationErrorMessage({
                  error: job.error,
                  fallback: "No se pudo leer la tarea",
                })}
              />
            </StackItem>
          ) : null}
          {job.data ? (
            <StackItem>
              <DescriptionList isHorizontal aria-label="Datos de la tarea">
                <DescriptionListGroup>
                  <DescriptionListTerm>Tarea</DescriptionListTerm>
                  <DescriptionListDescription>
                    {job.data.name ?? "-"}
                  </DescriptionListDescription>
                </DescriptionListGroup>
                <DescriptionListGroup>
                  <DescriptionListTerm>Estado</DescriptionListTerm>
                  <DescriptionListDescription>
                    <TaskStateLabel state={job.data.state} />
                  </DescriptionListDescription>
                </DescriptionListGroup>
                <DescriptionListGroup>
                  <DescriptionListTerm>Trabajador</DescriptionListTerm>
                  <DescriptionListDescription>
                    {job.data.worker ?? "-"}
                  </DescriptionListDescription>
                </DescriptionListGroup>
                <DescriptionListGroup>
                  <DescriptionListTerm>Error</DescriptionListTerm>
                  <DescriptionListDescription>
                    {job.data.error?.description ?? "-"}
                  </DescriptionListDescription>
                </DescriptionListGroup>
              </DescriptionList>
              <GatedButton
                variant="secondary"
                onClick={() => setConfirm("cancel")}
                isAriaDisabled={!!cancelBlocked}
                tooltipProps={
                  cancelBlocked ? { content: cancelBlocked } : undefined
                }
              >
                Cancelar tarea
              </GatedButton>
            </StackItem>
          ) : null}
          <StackItem>
            <Form
              onSubmit={(event) => {
                event.preventDefault();
                if (hours && domain) setConfirm("purge");
              }}
            >
              <FormGroup
                label="Purgar tareas terminadas de hace más de (horas)"
                fieldId="admin-purge-hours"
              >
                <TextInput
                  id="admin-purge-hours"
                  type="number"
                  inputMode="numeric"
                  value={hoursInput}
                  onChange={(_event, value) => setHoursInput(value)}
                  validated={hours ? "default" : "error"}
                />
                <FormHelperText>
                  <HelperText>
                    <HelperTextItem variant={hours ? "default" : "error"}>
                      {hours
                        ? "Por defecto, 7 días (168 horas)."
                        : "Ingresa un número entero de horas, desde 1"}
                    </HelperTextItem>
                  </HelperText>
                </FormHelperText>
              </FormGroup>
              <ActionGroup>
                <Button
                  type="submit"
                  variant="secondary"
                  isDisabled={!hours || !domain}
                >
                  Purgar tareas
                </Button>
              </ActionGroup>
            </Form>
          </StackItem>
        </Stack>
      </CardBody>
      <ConfirmActionModal
        isOpen={confirm === "cancel"}
        title="¿Cancelar la tarea?"
        body={`Se pide detener ${job.data?.name ?? "la tarea"} (${jobId}) del dominio ${lookup.domain}.`}
        confirmLabel="Cancelar tarea"
        cancelLabel="Volver"
        confirmVariant="primary"
        titleIconVariant="warning"
        isConfirming={cancel.isPending}
        onConfirm={() =>
          cancel.mutate(
            { domain: lookup.domain, jobId },
            { onSuccess: () => setConfirm(null) },
          )
        }
        onCancel={() => setConfirm(null)}
      />
      <ConfirmActionModal
        isOpen={confirm === "purge"}
        title="¿Purgar las tareas terminadas?"
        body={`Se borran las tareas terminadas de hace más de ${(hours ?? 0).toLocaleString("es-PE")} horas del dominio ${domain}. No se puede deshacer.`}
        confirmLabel="Purgar tareas"
        cancelLabel="Volver"
        titleIconVariant="warning"
        isConfirming={purge.isPending}
        onConfirm={() => {
          if (hours) {
            purge.mutate(
              { domain, olderThanHours: hours },
              { onSuccess: () => setConfirm(null) },
            );
          }
        }}
        onCancel={() => setConfirm(null)}
      />
    </Card>
  );
};
