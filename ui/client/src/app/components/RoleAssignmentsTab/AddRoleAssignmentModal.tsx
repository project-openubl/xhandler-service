import type React from "react";
import { useState } from "react";

import {
  Button,
  Form,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  Label,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  PaginationVariant,
  Radio,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
  type DataViewTrObject,
  useDataViewSelection,
} from "@patternfly/react-data-view";

import { dataViewBodyStates } from "@app/components/dataViewStates";
import { ListPagination } from "@app/components/ListPagination";
import { PageBulkSelect } from "@app/components/PageBulkSelect";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { TypeaheadSelect } from "@app/components/TypeaheadSelect";
import { DROPDOWN_PAGE_SIZE } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  findDomainByName,
  useDomainsListQuery,
} from "@app/queries/xhandler/domains";
import {
  type RoleAssignee,
  useRoleAssignmentsAddMutation,
} from "@app/queries/xhandler/roleAssignments";
import { useRolesListQuery } from "@app/queries/xhandler/roles";
import { getMutationErrorMessage } from "@app/utils/apiError";
import { notifyBatchResult } from "@app/utils/batchNotify";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { toPageParams } from "@app/utils/listState";

import { domainOptions } from "./domainOptions";
import { ADD_ROLE_ASSIGNMENT_STATE } from "./roleAssignmentsState";

type RoleRow = DataViewTrObject & { roleName: string };

/**
 * pulp's three scopes: global, on the objects inside a domain (`domain`), or on the Domain object
 * itself (`content_object`).
 */
type Scope = "global" | "domain" | "domain-object";

interface IAddRoleAssignmentModalInnerProps {
  kind: RoleAssignee;
  id: string;
  /** Username or group name, for the title and toasts. */
  name: string;
  onClose: () => void;
}

const AddRoleAssignmentModalInner: React.FC<
  IAddRoleAssignmentModalInnerProps
> = ({ kind, id, name, onClose }) => {
  const { addNotification } = useNotifications();
  const [scope, setScope] = useState<Scope>("global");
  const [domain, setDomain] = useState("");
  const [domainTerm, setDomainTerm] = useState("");
  // The user's own domains matching the term, searched server-side
  const debouncedDomainTerm = useDebouncedValue({ value: domainTerm.trim() });
  const { data: myDomains } = useDomainsListQuery({
    params: {
      limit: DROPDOWN_PAGE_SIZE,
      offset: 0,
      ordering: "name",
      name__icontains: debouncedDomainTerm || undefined,
    },
  });

  const [pagination, setPagination] = usePersistentState({
    ...ADD_ROLE_ASSIGNMENT_STATE.pagination,
    storage: "state",
  });
  const [filters, setFilters] = usePersistentState({
    ...ADD_ROLE_ASSIGNMENT_STATE.filters,
    storage: "state",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(ADD_ROLE_ASSIGNMENT_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });

  const { data, isLoading, error } = useRolesListQuery({
    params: {
      ...toPageParams(pagination),
      name__icontains: debouncedNombre || undefined,
    },
  });
  const roles = data?.results ?? [];

  // Each request settles on its own: failures arrive in the result, not in onError
  const addAssignments = useRoleAssignmentsAddMutation({
    onSuccess: (result, variables) =>
      notifyBatchResult({
        addNotification,
        result,
        noun: ["rol", "roles"],
        target: `${kind === "user" ? "al usuario" : "al grupo"} ${name}${
          variables.domain || variables.contentObject
            ? ` en el dominio ${domain.trim()}`
            : ""
        }`,
      }),
  });

  const columns: DataViewTh[] = [
    { cell: "Rol", props: { width: 35 } },
    { cell: "Descripción", props: { width: 50 } },
    { cell: "Permisos", props: { width: 15 } },
  ];

  const rows: RoleRow[] = roles.map((role) => ({
    id: role.id,
    roleName: role.name,
    row: [
      {
        cell: (
          <>
            {role.name}{" "}
            {role.locked ? (
              <Label isCompact color="grey">
                Bloqueado
              </Label>
            ) : null}
          </>
        ),
        props: { modifier: "truncate" as const },
      },
      {
        cell: role.description || "-",
        props: { modifier: "truncate" as const },
      },
      { cell: String(role.permissions.length) },
    ],
  }));

  const selection = useDataViewSelection<RoleRow>({
    matchOption: (a, b) => a.id === b.id,
  });
  const selectedCount = selection.selected.length;
  const isDomainMissing = scope !== "global" && !domain.trim();
  const isSubmitting = addAssignments.isPending;

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    hasSelectionColumn: true,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="No hay roles"
        filteredTitle="Ningún rol coincide con el filtro"
        isFiltered={!!filters.nombre.trim()}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  const handleAdd = async () => {
    // Assignments name a domain by its pk href, as pulpcore's: look the typed name up first
    let href: string | undefined;
    if (scope !== "global") {
      try {
        href = (await findDomainByName(domain.trim())).xh_href;
      } catch (error) {
        addNotification({
          variant: "danger",
          ...getMutationErrorMessage({
            error,
            fallback: `No se pudo asignar el rol en el dominio ${domain.trim()}`,
          }),
        });
        return;
      }
    }
    addAssignments.mutate(
      {
        kind,
        id,
        roles: selection.selected.map((row) => row.roleName),
        domain: scope === "domain" ? href : undefined,
        contentObject: scope === "domain-object" ? href : undefined,
      },
      // Keep the selection for a retry when nothing went through
      { onSuccess: ({ succeeded }) => succeeded.length > 0 && onClose() },
    );
  };

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={data?.count ?? 0}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <Modal
      isOpen
      onClose={onClose}
      variant="large"
      aria-labelledby="add-role-assignment-title"
    >
      <ModalHeader
        title="Asignar rol"
        labelId="add-role-assignment-title"
        description={`Los roles elegidos se asignan ${kind === "user" ? "al usuario" : "al grupo"} ${name}, globales o en un dominio.`}
      />
      <ModalBody>
        <Form onSubmit={(event) => event.preventDefault()}>
          <FormGroup
            role="radiogroup"
            label="Alcance"
            fieldId="role-scope"
            isInline
          >
            <Radio
              id="role-scope-global"
              name="role-scope"
              label="Global (todos los dominios y la plataforma)"
              isChecked={scope === "global"}
              onChange={() => setScope("global")}
            />
            <Radio
              id="role-scope-domain"
              name="role-scope"
              label="Sobre los objetos de un dominio (empresas, comprobantes, …)"
              isChecked={scope === "domain"}
              onChange={() => setScope("domain")}
            />
            <Radio
              id="role-scope-domain-object"
              name="role-scope"
              label="Sobre el dominio mismo"
              isChecked={scope === "domain-object"}
              onChange={() => setScope("domain-object")}
            />
          </FormGroup>
          {scope !== "global" ? (
            <FormGroup label="Dominio" fieldId="role-domain" isRequired>
              <TypeaheadSelect
                id="role-domain"
                ariaLabel="Dominio"
                placeholder="Escribe el nombre del dominio"
                options={domainOptions({
                  names: (myDomains?.results ?? []).flatMap((item) =>
                    item.name ? [item.name] : [],
                  ),
                  term: domainTerm,
                })}
                value={domain}
                onChange={setDomain}
                onFilterChange={setDomainTerm}
              />
              <FormHelperText>
                <HelperText>
                  <HelperTextItem>
                    Tus dominios, o el nombre exacto de otro dominio.
                  </HelperTextItem>
                </HelperText>
              </FormHelperText>
            </FormGroup>
          ) : null}
        </Form>
        <DataView activeState={activeState} selection={selection}>
          <DataViewToolbar
            clearAllFilters={clearAllFilters}
            bulkSelect={
              <PageBulkSelect pageRows={rows} selection={selection} />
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
                  title="Rol"
                  placeholder="Filtrar por nombre"
                />
              </DataViewFilters>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de roles para asignar"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          onClick={handleAdd}
          isDisabled={selectedCount === 0 || isDomainMissing || isSubmitting}
          isLoading={isSubmitting}
        >
          {selectedCount > 0 ? `Asignar (${selectedCount})` : "Asignar"}
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </Modal>
  );
};

interface IAddRoleAssignmentModalProps extends IAddRoleAssignmentModalInnerProps {
  isOpen: boolean;
}

/** Mounted only while open, so its scope, filter and selection reset on every open. */
export const AddRoleAssignmentModal: React.FC<IAddRoleAssignmentModalProps> = ({
  isOpen,
  ...props
}) => (isOpen ? <AddRoleAssignmentModalInner {...props} /> : null);
