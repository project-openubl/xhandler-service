import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";

import { PaginationVariant } from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
  type DataViewTr,
} from "@patternfly/react-data-view";
import { ActionsColumn } from "@patternfly/react-table";

import type { RoleAssignmentView } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { GatedButton } from "@app/components/GatedButton";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { RENDER_DATE_FORMAT } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useDomainDetailQuery,
  useDomainNamesQuery,
} from "@app/queries/xhandler/domains";
import {
  type RoleAssignee,
  useRoleAssignmentRemoveMutation,
  useRoleAssignmentsListQuery,
} from "@app/queries/xhandler/roleAssignments";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { toPageParams } from "@app/utils/listState";

import { AddRoleAssignmentModal } from "./AddRoleAssignmentModal";
import { hrefName, NO_DOMAIN_HREF } from "./domainOptions";
import { ROLE_ASSIGNMENTS_STATE } from "./roleAssignmentsState";

interface IRoleAssignmentsTabProps {
  kind: RoleAssignee;
  /** The user's or group's id. */
  id: string;
  /** Username or group name, for toasts and confirmations. */
  name: string;
}

const KIND_WORDS: Record<RoleAssignee, string> = {
  user: "al usuario",
  group: "al grupo",
};

/**
 * The roles of a user or group, global or on a domain, with assign and remove (pulpcore's user
 * and group roles, ADR 0017). Needs `xhandler.manage_roles_user` / `manage_roles_group`.
 */
export const RoleAssignmentsTab: React.FC<IRoleAssignmentsTabProps> = ({
  kind,
  id,
  name,
}) => {
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();
  const gate = disabledProps(
    kind === "user"
      ? "xhandler.manage_roles_user"
      : "xhandler.manage_roles_group",
  );
  const [isAddOpen, setIsAddOpen] = useState(false);
  const [removeTarget, setRemoveTarget] = useState<RoleAssignmentView | null>(
    null,
  );

  const removeAssignment = useRoleAssignmentRemoveMutation({
    onSuccess: (_data, { assignment }) =>
      addNotification({
        variant: "success",
        title: `Se quitó el rol ${assignment.role} ${KIND_WORDS[kind]} ${name}`,
      }),
    onError: (error, { assignment }) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: `No se pudo quitar el rol ${assignment.role}`,
        }),
      }),
  });

  const [pagination, setPagination] = usePersistentState({
    ...ROLE_ASSIGNMENTS_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...ROLE_ASSIGNMENTS_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(ROLE_ASSIGNMENTS_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedRol = useDebouncedValue({ value: filters.rol.trim() });
  const debouncedDominio = useDebouncedValue({ value: filters.dominio.trim() });

  // Assignments name domains by pk href, as pulpcore's: the typed name is looked up first
  const filterDomain = useDomainDetailQuery({ domain: debouncedDominio });
  const domainFilter = !debouncedDominio
    ? undefined
    : filterDomain.isError
      ? NO_DOMAIN_HREF
      : filterDomain.data?.xh_href;

  const { data, isLoading, error } = useRoleAssignmentsListQuery({
    kind,
    id,
    params: {
      ...toPageParams(pagination),
      role: debouncedRol || undefined,
      domain: domainFilter,
    },
  });
  const assignments = data?.results ?? [];
  const domainNames = useDomainNamesQuery({
    hrefs: assignments.flatMap((assignment) =>
      domainHrefOf(assignment) ? [domainHrefOf(assignment)!] : [],
    ),
  });

  const columns: DataViewTh[] = [
    { cell: "Rol", props: { width: 25 } },
    { cell: "Descripción", props: { width: 30 } },
    { cell: "Permisos", props: { width: 10 } },
    { cell: "Dónde", props: { width: 20 } },
    { cell: "Asignado", props: { width: 15 } },
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];

  const rows: DataViewTr[] = assignments.map((assignment) => ({
    id: assignment.xh_href,
    row: [
      { cell: assignment.role, props: { modifier: "truncate" as const } },
      {
        cell: assignment.description || "-",
        props: { modifier: "truncate" as const },
      },
      { cell: String(assignment.permissions.length) },
      {
        cell: <AssignmentPlace assignment={assignment} names={domainNames} />,
        props: { modifier: "truncate" as const },
      },
      { cell: dayjs(assignment.xh_created).format(RENDER_DATE_FORMAT) },
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Quitar",
                onClick: () => setRemoveTarget(assignment),
                ...gate,
              },
            ]}
            popperProps={{ position: "right" }}
          />
        ),
        props: { isActionCell: true },
      },
    ],
  }));

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={data?.count ?? 0}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  const isFiltered = !!(filters.rol.trim() || filters.dominio.trim());
  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={
          kind === "user"
            ? "El usuario no tiene roles asignados"
            : "El grupo no tiene roles asignados"
        }
        filteredTitle="Ningún rol coincide con los filtros"
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  return (
    <>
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
                filterId="rol"
                title="Rol"
                placeholder="Filtrar por rol"
              />
              <DataViewTextFilter
                filterId="dominio"
                title="Dominio"
                placeholder="Nombre exacto del dominio"
              />
            </DataViewFilters>
          }
          actions={
            <GatedButton
              variant="primary"
              onClick={() => setIsAddOpen(true)}
              {...gate}
            >
              Asignar rol
            </GatedButton>
          }
          pagination={pager(PaginationVariant.top)}
        />
        <DataViewTable
          aria-label="Tabla de roles asignados"
          columns={columns}
          rows={rows}
          bodyStates={bodyStates}
        />
        <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
      </DataView>

      <AddRoleAssignmentModal
        isOpen={isAddOpen}
        kind={kind}
        id={id}
        name={name}
        onClose={() => setIsAddOpen(false)}
      />

      <ConfirmActionModal
        isOpen={removeTarget !== null}
        title="¿Quitar el rol?"
        body={`${name} dejará de tener el rol ${removeTarget?.role ?? ""} ${
          removeTarget ? placeText(removeTarget, domainNames) : ""
        }.`}
        confirmLabel="Quitar"
        isConfirming={removeAssignment.isPending}
        onConfirm={() =>
          removeTarget &&
          removeAssignment.mutate(
            { kind, id, assignment: removeTarget },
            { onSuccess: () => setRemoveTarget(null) },
          )
        }
        onCancel={() => setRemoveTarget(null)}
      />
    </>
  );
};

/** The domain an assignment names, by href: on its objects (`domain`) or on itself. */
const domainHrefOf = (assignment: RoleAssignmentView): string | undefined =>
  assignment.domain ??
  (assignment.content_object_prn?.startsWith("prn:xhandler.domain:")
    ? (assignment.content_object ?? undefined)
    : undefined);

/** Where an assignment applies, in words (pulp's three scopes). */
const placeText = (
  assignment: RoleAssignmentView,
  names: Record<string, string>,
): string => {
  const href = domainHrefOf(assignment);
  const name = href ? (names[href] ?? hrefName(href)) : undefined;
  if (assignment.domain) {
    return `sobre los objetos del dominio ${name}`;
  }
  if (name) {
    return `sobre el dominio ${name}`;
  }
  if (assignment.content_object_prn) {
    return `sobre ${assignment.content_object_prn}`;
  }
  return "global";
};

interface IAssignmentPlaceProps {
  assignment: RoleAssignmentView;
  names: Record<string, string>;
}

const AssignmentPlace: React.FC<IAssignmentPlaceProps> = ({
  assignment,
  names,
}) => {
  const href = domainHrefOf(assignment);
  if (!href) {
    return <>{assignment.content_object_prn ?? "Global"}</>;
  }
  const domainName = names[href];
  const prefix = assignment.domain ? "Objetos de " : "Dominio ";
  if (!domainName) {
    // A domain the caller can't list: its pk, without a link
    return (
      <>
        {prefix}
        {hrefName(href)}
      </>
    );
  }
  return (
    <>
      {prefix}
      <Link to="/dominios/$domain" params={{ domain: domainName }}>
        {domainName}
      </Link>
    </>
  );
};
