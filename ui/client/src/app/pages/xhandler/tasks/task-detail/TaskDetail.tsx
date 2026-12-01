import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";

import {
  Breadcrumb,
  BreadcrumbItem,
  Card,
  CardBody,
  CardTitle,
  CodeBlock,
  CodeBlockCode,
  Content,
  ContentVariants,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Flex,
  FlexItem,
  List,
  ListItem,
  PageSection,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { GatedButton } from "@app/components/GatedButton";
import { TaskStateLabel } from "@app/components/TaskStateLabel";
import {
  DEFAULT_REFETCH_INTERVAL,
  RENDER_DATETIME_FORMAT,
} from "@app/constants";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import {
  documentIdOfResource,
  isTaskCancelable,
  isTerminalTaskState,
  useSuspenseTaskDetailQuery,
  useTaskCancelMutation,
} from "@app/queries/xhandler/tasks";
import { getMutationErrorMessage } from "@app/utils/apiError";

const formatTime = (value: string | undefined): string =>
  value ? dayjs(value).format(RENDER_DATETIME_FORMAT) : "-";

const hasEntries = (value: Record<string, unknown> | undefined) =>
  !!value && Object.keys(value).length > 0;

interface ITaskDetailProps {
  taskId: string;
}

/**
 * One task as pulpcore shows it (ADR 0007): state, times, resources, result and error,
 * refreshed while it can still change.
 */
export const TaskDetail: React.FC<ITaskDetailProps> = ({ taskId }) => {
  const domain = useSelectedDomain();
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useDomainPermissions();
  const [isCancelOpen, setIsCancelOpen] = useState(false);

  const { data: task } = useSuspenseTaskDetailQuery({
    taskId,
    options: {
      refetchInterval: (query) =>
        isTerminalTaskState(query.state.data?.state)
          ? false
          : DEFAULT_REFETCH_INTERVAL,
    },
  });

  const cancelTask = useTaskCancelMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "info",
        title: `Se solicitó cancelar la tarea ${data.name ?? ""}`.trim(),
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

  const resourceList = (resources: string[] | undefined) =>
    resources?.length ? (
      <List isPlain>
        {resources.map((resource) => {
          const documentId = documentIdOfResource(resource);
          return (
            <ListItem key={resource}>
              {documentId ? (
                <Link
                  to="/dominios/$domain/documentos/$documentId"
                  params={{ domain, documentId }}
                >
                  {resource}
                </Link>
              ) : (
                resource
              )}
            </ListItem>
          );
        })}
      </List>
    ) : (
      "-"
    );

  const fields: { label: string; value: React.ReactNode }[] = [
    { label: "Estado", value: <TaskStateLabel state={task.state} /> },
    { label: "Identificador", value: task.prn ?? "-" },
    { label: "Creada", value: formatTime(task.xh_created) },
    { label: "En cola desde", value: formatTime(task.unblocked_at) },
    { label: "Iniciada", value: formatTime(task.started_at) },
    { label: "Terminada", value: formatTime(task.finished_at) },
    { label: "Correlación", value: task.logging_cid || "-" },
    {
      label: "Recursos reservados",
      value: resourceList(task.reserved_resources_record),
    },
    {
      label: "Recursos creados",
      value: resourceList(task.created_resource_prns),
    },
    {
      label: "Tareas hijas",
      value: task.child_tasks?.length ? String(task.child_tasks.length) : "-",
    },
  ];

  const cancelReason = !can("xhandler.change_task")
    ? disabledProps("xhandler.change_task")
    : isTaskCancelable(task.state)
      ? {}
      : {
          isAriaDisabled: true,
          tooltipProps: {
            content: "Solo se cancela una tarea en espera o en ejecución.",
          },
        };

  return (
    <>
      <DocumentTitle title={`Tarea ${task.name ?? ""}`.trim()} />
      <PageSection>
        <Breadcrumb>
          <BreadcrumbItem>
            <Link to="/dominios/$domain/tareas" params={{ domain }}>
              Tareas
            </Link>
          </BreadcrumbItem>
          <BreadcrumbItem isActive>{task.name ?? "Tarea"}</BreadcrumbItem>
        </Breadcrumb>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>
              {task.name ?? "Tarea"}
            </Content>
          </FlexItem>
          <FlexItem>
            <GatedButton
              variant="secondary"
              onClick={() => setIsCancelOpen(true)}
              {...cancelReason}
            >
              Cancelar
            </GatedButton>
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        <Stack hasGutter>
          <StackItem>
            <Card>
              <CardTitle component="h2">Detalle</CardTitle>
              <CardBody>
                <DescriptionList
                  aria-label="Detalle de la tarea"
                  isCompact
                  isHorizontal
                >
                  {fields.map(({ label, value }) => (
                    <DescriptionListGroup key={label}>
                      <DescriptionListTerm>{label}</DescriptionListTerm>
                      <DescriptionListDescription>
                        {value}
                      </DescriptionListDescription>
                    </DescriptionListGroup>
                  ))}
                </DescriptionList>
              </CardBody>
            </Card>
          </StackItem>
          {hasEntries(task.error) ? (
            <StackItem>
              <Card>
                <CardTitle component="h2">Error</CardTitle>
                <CardBody>
                  <CodeBlock>
                    <CodeBlockCode>
                      {JSON.stringify(task.error, null, 2)}
                    </CodeBlockCode>
                  </CodeBlock>
                </CardBody>
              </Card>
            </StackItem>
          ) : null}
          {hasEntries(task.result) ? (
            <StackItem>
              <Card>
                <CardTitle component="h2">Resultado</CardTitle>
                <CardBody>
                  <CodeBlock>
                    <CodeBlockCode>
                      {JSON.stringify(task.result, null, 2)}
                    </CodeBlockCode>
                  </CodeBlock>
                </CardBody>
              </Card>
            </StackItem>
          ) : null}
        </Stack>
      </PageSection>
      <ConfirmActionModal
        isOpen={isCancelOpen}
        title="¿Cancelar la tarea?"
        body={`La tarea ${task.name ?? ""} se detendrá; si ya está en ejecución, terminará su paso actual.`}
        confirmLabel="Cancelar tarea"
        cancelLabel="Volver"
        confirmVariant="primary"
        titleIconVariant="warning"
        isConfirming={cancelTask.isPending}
        onConfirm={() =>
          cancelTask.mutate(task, { onSuccess: () => setIsCancelOpen(false) })
        }
        onCancel={() => setIsCancelOpen(false)}
      />
    </>
  );
};
