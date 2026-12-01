import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";

import {
  Content,
  ContentVariants,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Label,
  LabelGroup,
  PageSection,
  PaginationVariant,
  Spinner,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
  type DataViewTr,
  type ExpandableContent,
} from "@patternfly/react-data-view";
import CubesIcon from "@patternfly/react-icons/dist/esm/icons/cubes-icon";
import { ActionsColumn } from "@patternfly/react-table";

import type { Domain } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainModal } from "@app/components/DomainModal";
import { DomainStorageDetails } from "@app/components/DomainStorageDetails";
import { GatedButton } from "@app/components/GatedButton";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { DEFAULT_DOMAIN } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { domainDeniedProps } from "@app/hooks/useDomainPermissions";
import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import { useTaskReporter } from "@app/hooks/useTaskReporter";
import {
  isDomainDeleting,
  isDomainInFlight,
  useDomainDeleteMutation,
  useDomainsListQuery,
  useMyDomainsPermissionsQueries,
} from "@app/queries/xhandler/domains";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { toPageParams } from "@app/utils/listState";
import type { DomainPermission } from "@app/utils/permissions";
import { columnSort } from "@app/utils/sortHelpers";

import { DomainMigrateModal } from "./components/DomainMigrateModal";
import { EditDomainLabelsModal } from "./components/EditDomainLabelsModal";
import { DOMAIN_LIST_STATE, DOMAIN_SORT_KEYS } from "./domainListState";

/**
 * Dominios, mounted only with domains enabled (as pulp-ui-2's DomainsGuard), so its queries don't
 * run otherwise: with domains disabled everything is the default domain's.
 */
export const DomainList: React.FC = () => {
  const domainsEnabled = useDomainsEnabled();
  if (!domainsEnabled) {
    return (
      <>
        <DocumentTitle title="Dominios" />
        <PageSection>
          <EmptyState
            titleText="Los dominios están desactivados"
            headingLevel="h1"
            icon={CubesIcon}
          >
            <EmptyStateBody>
              Esta instalación trabaja con un solo dominio, el predeterminado (
              {DEFAULT_DOMAIN}): sus empresas y comprobantes están en{" "}
              <Link
                to="/dominios/$domain/empresas"
                params={{ domain: DEFAULT_DOMAIN }}
              >
                Empresas
              </Link>
              .
            </EmptyStateBody>
          </EmptyState>
        </PageSection>
      </>
    );
  }
  return <DomainTable />;
};

/** pulpcore forbids editing or deleting the default domain. */
const DEFAULT_DOMAIN_REASON = {
  isAriaDisabled: true,
  tooltipProps: {
    content: "El dominio predeterminado no se puede modificar ni eliminar.",
  },
};

/** The Almacenamiento column: it expands into the domain's storage details. */
const STORAGE_COLUMN_INDEX = 3;

interface IDomainLabelsCellProps {
  labels?: Record<string, string>;
}

const DomainLabelsCell: React.FC<IDomainLabelsCellProps> = ({ labels }) => {
  const entries = Object.entries(labels ?? {});
  if (entries.length === 0) return "-";
  return (
    <LabelGroup numLabels={3} isCompact aria-label="Etiquetas">
      {entries.map(([key, value]) => (
        <Label key={key} isCompact>
          {value ? `${key}=${value}` : key}
        </Label>
      ))}
    </LabelGroup>
  );
};

interface IDomainStatusCellProps {
  domain: Domain;
}

/** An operation in flight on the domain, as pulp-ui-2's ResourceTaskStatus. */
const DomainStatusCell: React.FC<IDomainStatusCellProps> = ({ domain }) => {
  if (!isDomainInFlight(domain)) return "-";
  const text = isDomainDeleting(domain)
    ? "Eliminando…"
    : "Migrando almacenamiento…";
  return (
    <Label
      color="orange"
      isCompact
      icon={<Spinner size="sm" aria-label={text} />}
    >
      {text}
    </Label>
  );
};

/**
 * The domains the user belongs to, as pulp-ui-2's domain list (ADR 0011): paged, filtered by
 * name and labels, sortable by name, each row's storage in an expandable cell and a status column
 * while an operation runs. Each row's actions follow that row's permissions.
 */
const DomainTable: React.FC = () => {
  const [modalTarget, setModalTarget] = useState<"create" | Domain | null>(
    null,
  );
  const [labelsTarget, setLabelsTarget] = useState<Domain | null>(null);
  const [migrateTarget, setMigrateTarget] = useState<Domain | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<Domain | null>(null);
  const { addNotification } = useNotifications();
  const { reportStarted } = useTaskReporter();
  const { disabledProps, me } = useGlobalPermissions();

  const [pagination, setPagination] = usePersistentState({
    ...DOMAIN_LIST_STATE.pagination,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const [sort, setSort] = usePersistentState({
    ...DOMAIN_LIST_STATE.sort,
    storage: "url",
  });
  const { sortProps } = columnSort({
    columnKeys: DOMAIN_SORT_KEYS,
    sort,
    onSort: (next) => {
      setSort(next);
      toFirstPage();
    },
  });
  const [filters, setFilters] = usePersistentState({
    ...DOMAIN_LIST_STATE.filters,
    storage: "url",
  });
  const clearAllFilters = () => {
    setFilters(DOMAIN_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });
  const debouncedEtiqueta = useDebouncedValue({
    value: filters.etiqueta.trim(),
  });
  const {
    data: page,
    isLoading,
    error,
  } = useDomainsListQuery({
    params: {
      ...toPageParams(pagination),
      ordering: `${sort.direction === "desc" ? "-" : ""}${sort.sortBy}`,
      name__icontains: debouncedNombre || undefined,
      pulp_label_select: debouncedEtiqueta || undefined,
    },
  });
  const data = page?.results ?? [];

  const deleteDomain = useDomainDeleteMutation({
    onSuccess: (response, deleted) => {
      reportStarted({
        response,
        title: `Se está eliminando el dominio ${deleted.name ?? ""}`.trim(),
      });
      const lastDomain = useLastDomainStore.getState();
      if (lastDomain.lastDomain === deleted.name) {
        lastDomain.reset();
      }
    },
    onError: (error, deleted) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback:
            `No se pudo eliminar el dominio ${deleted.name ?? ""}`.trim(),
        }),
      }),
  });

  // A status column only while an operation runs, so it isn't a column of dashes
  const hasInFlight = data.some(isDomainInFlight);
  const columns: DataViewTh[] = [
    { cell: "Dominio", props: { sort: sortProps("name"), width: 20 } },
    {
      cell: "Descripción",
      props: { width: hasInFlight ? (35 as const) : (40 as const) },
    },
    { cell: "Etiquetas", props: { width: 20 } },
    {
      cell: "Almacenamiento",
      props: { width: hasInFlight ? (15 as const) : (20 as const) },
    },
    ...(hasInFlight ? [{ cell: "Estado", props: { width: 10 as const } }] : []),
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];

  const isSuperuser = !!me?.is_platform_admin;
  const rowPermissions = useMyDomainsPermissionsQueries({
    domains: data.map((d) => d.name ?? "").filter(Boolean),
    enabled: !!me && !isSuperuser,
  });

  /** A row action the row's own permission, the default domain and an operation in flight gate. */
  const gate = ({
    domain,
    permission,
  }: {
    domain: Domain;
    permission: DomainPermission;
  }) => {
    if (isDomainInFlight(domain)) return { isDisabled: true };
    if (domain.name === DEFAULT_DOMAIN) return DEFAULT_DOMAIN_REASON;
    // The row's own permissions (my_permissions per domain): the list spans domains. The superuser
    // may do anything; until they load nothing is disabled, the server still enforces
    const permissions = rowPermissions[domain.name ?? ""];
    return isSuperuser || !permissions || permissions.includes(permission)
      ? {}
      : domainDeniedProps(permission);
  };

  const rows: DataViewTr[] = data.map((domain) => ({
    id: domain.id ?? domain.name ?? "",
    row: [
      {
        cell:
          domain.name && !isDomainDeleting(domain) ? (
            <Link
              to="/dominios/$domain/empresas"
              params={{ domain: domain.name }}
            >
              {domain.name}
            </Link>
          ) : (
            // A deleting domain's pages are gone: its name, without a link
            domain.name || "-"
          ),
        props: { modifier: "truncate" as const, dataLabel: "Dominio" },
      },
      {
        cell: domain.description || "-",
        props: { modifier: "truncate" as const, dataLabel: "Descripción" },
      },
      {
        cell: <DomainLabelsCell labels={domain.labels} />,
        props: { dataLabel: "Etiquetas" },
      },
      {
        cell:
          domain.storage_class === "s3"
            ? `S3: ${domain.storage_settings?.bucket ?? "-"}`
            : "Predeterminado",
        props: { dataLabel: "Almacenamiento" },
      },
      ...(hasInFlight
        ? [
            {
              cell: <DomainStatusCell domain={domain} />,
              props: { dataLabel: "Estado" },
            },
          ]
        : []),
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Editar",
                onClick: () => setModalTarget(domain),
                ...gate({ domain, permission: "xhandler.change_domain" }),
              },
              {
                title: "Editar etiquetas",
                onClick: () => setLabelsTarget(domain),
                ...gate({ domain, permission: "xhandler.change_domain" }),
              },
              {
                title: "Migrar almacenamiento",
                onClick: () => setMigrateTarget(domain),
                ...gate({ domain, permission: "xhandler.change_domain" }),
              },
              {
                title: "Eliminar",
                onClick: () => setDeleteTarget(domain),
                ...gate({ domain, permission: "xhandler.delete_domain" }),
              },
            ]}
            popperProps={{ position: "right" }}
          />
        ),
        props: { isActionCell: true },
      },
    ],
  }));

  // The storage cell expands into the domain's storage details (compound expansion)
  const expandedRows: ExpandableContent[] = data.map((domain) => ({
    rowId: domain.id ?? domain.name ?? "",
    columnId: STORAGE_COLUMN_INDEX,
    content: <DomainStorageDetails domain={domain} />,
  }));

  const isFiltered = !!filters.nombre.trim() || !!filters.etiqueta.trim();
  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={
          pagination.page > 1
            ? "No hay más dominios"
            : "Aún no perteneces a ningún dominio"
        }
        body="Crea un dominio, si puedes, o pide a un administrador de un dominio que te asigne un rol en él."
        filteredTitle="Ningún dominio coincide con el filtro"
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={page?.count ?? 0}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <>
      <DocumentTitle title="Dominios" />
      <PageSection>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>Dominios</Content>
            <Content component={ContentVariants.p}>
              Un dominio es un espacio aislado, como en Pulp: sus empresas,
              comprobantes y accesos, con su propio almacenamiento.
            </Content>
          </FlexItem>
          <FlexItem>
            <GatedButton
              variant="primary"
              onClick={() => setModalTarget("create")}
              {...disabledProps("xhandler.add_domain")}
            >
              Nuevo dominio
            </GatedButton>
          </FlexItem>
        </Flex>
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
                <DataViewTextFilter
                  filterId="etiqueta"
                  title="Etiqueta"
                  placeholder="clave, clave=valor, !clave…"
                />
              </DataViewFilters>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de dominios"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
            isExpandable={expandedRows.length > 0}
            expandedRows={expandedRows}
            indexBy="id"
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>
      <DomainModal
        isOpen={modalTarget !== null}
        domain={
          modalTarget === "create" ? undefined : (modalTarget ?? undefined)
        }
        onClose={() => setModalTarget(null)}
      />
      {labelsTarget ? (
        <EditDomainLabelsModal
          domain={labelsTarget}
          onClose={() => setLabelsTarget(null)}
        />
      ) : null}
      {migrateTarget ? (
        <DomainMigrateModal
          domain={migrateTarget}
          onClose={() => setMigrateTarget(null)}
        />
      ) : null}
      <ConfirmActionModal
        isOpen={deleteTarget !== null}
        title="¿Eliminar el dominio?"
        titleIconVariant="warning"
        body="Solo se puede eliminar un dominio sin empresas. Se borran para siempre sus datos, accesos y archivos, y su nombre queda libre; si necesitas conservar sus comprobantes, descarga antes una exportación. No se puede deshacer."
        confirmText={deleteTarget?.name ?? ""}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteDomain.isPending}
        onConfirm={() =>
          deleteTarget &&
          deleteDomain.mutate(deleteTarget, {
            onSuccess: () => setDeleteTarget(null),
          })
        }
        onCancel={() => setDeleteTarget(null)}
      />
    </>
  );
};
