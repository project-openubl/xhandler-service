import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";

import {
  Content,
  ContentVariants,
  PageSection,
  PaginationVariant,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import { ActionsColumn, type IAction } from "@patternfly/react-table";

import type { Task } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainContextSelector } from "@app/components/DomainContextSelector";
import { ListPagination } from "@app/components/ListPagination";
import { SingleSelectFilter } from "@app/components/SingleSelectFilter";
import { TableEmptyState } from "@app/components/TableEmptyState";
import {
  TASK_STATE_PRESENTATION,
  TaskStateLabel,
} from "@app/components/TaskStateLabel";
import {
  DEFAULT_REFETCH_INTERVAL,
  RENDER_DATETIME_FORMAT,
} from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import {
  isTaskCancelable,
  isTerminalTaskState,
  TASK_STATES,
  taskErrorText,
  taskIdOf,
  useTaskCancelMutation,
  useTaskDeleteMutation,
  useTasksListQuery,
} from "@app/queries/xhandler/tasks";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { toPageParams } from "@app/utils/listState";

import { TASK_LIST_STATE } from "./taskListState";

const STATE_OPTIONS = TASK_STATES.map((state) => ({
  value: state,
  label: TASK_STATE_PRESENTATION[state].label,
}));

const formatTime = (value: string | undefined): string =>
  value ? dayjs(value).format(RENDER_DATETIME_FORMAT) : "-";

/** The domain's tasks, as pulp-ui-2's task list (ADR 0007). */
export const TaskList: React.FC = () => {
  const domain = useSelectedDomain();
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useDomainPermissions();
  const [cancelTarget, setCancelTarget] = useState<Task | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<Task | null>(null);

  const [pagination, setPagination] = usePersistentState({
    ...TASK_LIST_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...TASK_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(TASK_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };

  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });

  const { data, isLoading, error } = useTasksListQuery({
    params: {
      ...toPageParams(pagination),
      state: filters.estado[0],
      name__contains: debouncedNombre || undefined,
    },
    options: {
      // Server-derived state: poll while a task on the page can still change.
      refetchInterval: (query) =>
        query.state.data?.results?.some(
          (task) => !isTerminalTaskState(task.state),
        )
          ? DEFAULT_REFETCH_INTERVAL
          : false,
    },
  });
  const tasks = data?.results ?? [];

  const cancelTask = useTaskCancelMutation({
    onSuccess: (task) =>
      addNotification({
        variant: "info",
        title: `Se solicitó cancelar la tarea ${task.name ?? ""}`.trim(),
      }),
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo cancelar la tarea",
        }),
      }),
  });
  const deleteTask = useTaskDeleteMutation({
    onSuccess: (_data, task) =>
      addNotification({
        variant: "success",
        title: `Se eliminó la tarea ${task.name ?? ""}`.trim(),
      }),
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo eliminar la tarea",
        }),
      }),
  });

  const actionsFor = (task: Task): IAction[] => [
    {
      title: "Cancelar",
      onClick: () => setCancelTarget(task),
      isAriaDisabled:
        !can("xhandler.change_task") || !isTaskCancelable(task.state),
      tooltipProps: !can("xhandler.change_task")
        ? disabledProps("xhandler.change_task").tooltipProps
        : !isTaskCancelable(task.state)
          ? { content: "Solo se cancela una tarea en espera o en ejecución." }
          : undefined,
    },
    {
      title: "Eliminar",
      onClick: () => setDeleteTarget(task),
      isAriaDisabled:
        !can("xhandler.delete_task") || !isTerminalTaskState(task.state),
      tooltipProps: !can("xhandler.delete_task")
        ? disabledProps("xhandler.delete_task").tooltipProps
        : !isTerminalTaskState(task.state)
          ? { content: "Solo se elimina una tarea terminada." }
          : undefined,
    },
  ];

  const columns: DataViewTh[] = [
    { cell: "Tarea", props: { width: 25 } },
    { cell: "Estado", props: { width: 15 } },
    { cell: "Creada", props: { width: 15 } },
    { cell: "Terminada", props: { width: 15 } },
    { cell: "Error", props: { width: 30 } },
    { cell: "" },
  ];

  const rows = tasks.map((task) => ({
    id: taskIdOf(task),
    row: [
      {
        cell: taskIdOf(task) ? (
          <Link
            to="/dominios/$domain/tareas/$taskId"
            params={{ domain, taskId: taskIdOf(task) }}
          >
            {task.name ?? taskIdOf(task)}
          </Link>
        ) : (
          (task.name ?? "-")
        ),
        props: { modifier: "truncate" as const },
      },
      { cell: <TaskStateLabel state={task.state} /> },
      { cell: formatTime(task.xh_created) },
      { cell: formatTime(task.finished_at) },
      {
        cell: taskErrorText(task) ?? "-",
        props: { modifier: "truncate" as const },
      },
      {
        cell: (
          <ActionsColumn
            items={actionsFor(task)}
            popperProps={{ position: "right" }}
          />
        ),
        props: { isActionCell: true },
      },
    ],
  }));

  const isFiltered = filters.estado.length > 0 || Boolean(debouncedNombre);

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="No hay tareas"
        body="Los envíos a SUNAT, reportes y otras tareas en segundo plano aparecerán aquí."
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={data?.count ?? 0}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <>
      <DocumentTitle title="Tareas" />
      <DomainContextSelector />
      <PageSection>
        <Content component={ContentVariants.h1}>Tareas</Content>
        <Content component={ContentVariants.p}>
          Las tareas en segundo plano de este dominio y su estado.
        </Content>
      </PageSection>
      <PageSection>
        <DataView activeState={activeState}>
          <DataViewToolbar
            clearAllFilters={clearAllFilters}
            customLabelGroupContent={
              <ClearFiltersButton onClick={clearAllFilters} />
            }
            filters={
              <DataViewFilters
                values={filters}
                onChange={(_key, next) => {
                  setFilters((prev) => ({ ...prev, ...next }));
                  toFirstPage();
                }}
              >
                <DataViewTextFilter
                  filterId="nombre"
                  title="Nombre"
                  placeholder="Filtrar por nombre"
                />
                {/* The API filters one state at a time. */}
                <SingleSelectFilter
                  filterId="estado"
                  title="Estado"
                  placeholder="Filtrar por estado"
                  options={STATE_OPTIONS}
                />
              </DataViewFilters>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de tareas"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>

      <ConfirmActionModal
        isOpen={cancelTarget !== null}
        title="¿Cancelar la tarea?"
        body={`La tarea ${cancelTarget?.name ?? ""} se detendrá; si ya está en ejecución, terminará su paso actual.`}
        confirmLabel="Cancelar tarea"
        cancelLabel="Volver"
        confirmVariant="primary"
        titleIconVariant="warning"
        isConfirming={cancelTask.isPending}
        onConfirm={() =>
          cancelTarget &&
          cancelTask.mutate(cancelTarget, {
            onSuccess: () => setCancelTarget(null),
          })
        }
        onCancel={() => setCancelTarget(null)}
      />
      <ConfirmActionModal
        isOpen={deleteTarget !== null}
        title="¿Eliminar la tarea?"
        body={`Se borra el registro de la tarea ${deleteTarget?.name ?? ""}; no cambia lo que hizo.`}
        confirmLabel="Eliminar"
        isConfirming={deleteTask.isPending}
        onConfirm={() =>
          deleteTarget &&
          deleteTask.mutate(deleteTarget, {
            onSuccess: () => setDeleteTarget(null),
          })
        }
        onCancel={() => setDeleteTarget(null)}
      />
    </>
  );
};
