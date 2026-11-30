import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";

import {
  Button,
  Content,
  ContentVariants,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Label,
  PageSection,
  Spinner,
} from "@patternfly/react-core";
import { DataView, DataViewTable } from "@patternfly/react-data-view";
import CubesIcon from "@patternfly/react-icons/dist/esm/icons/cubes-icon";
import { ActionsColumn } from "@patternfly/react-table";

import type { DomainSummary } from "@app/client/xhandler";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { DEFAULT_DOMAIN } from "@app/constants";
import { domainDeniedProps } from "@app/hooks/useDomainPermissions";
import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  isDomainDeleting,
  useDomainDeleteMutation,
  useMyDomainsQuery,
} from "@app/queries/xhandler/domains";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";

import { CreateDomainModal } from "./components/CreateDomainModal";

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

/**
 * The domains the user belongs to, the top of domain → company (ADR 0002). The API answers
 * every domain at once (unpaged), so the table doesn't page. Anyone can create their own
 * domain from here (ADR 0011).
 */
const DomainTable: React.FC = () => {
  const { data, isLoading, error } = useMyDomainsQuery();
  const [isCreateOpen, setIsCreateOpen] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<DomainSummary | null>(null);
  const { addNotification } = useNotifications();

  const deleteDomain = useDomainDeleteMutation({
    onSuccess: (_data, deleted) => {
      addNotification({
        variant: "info",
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

  // A Status column only while a domain is being deleted, as pulp-ui-2's task status
  const hasDeleting = (data ?? []).some(isDomainDeleting);
  const columns: DataViewTh[] = [
    { cell: "Dominio", props: { width: 30 } },
    {
      cell: "Descripción",
      props: { width: hasDeleting ? (35 as const) : (50 as const) },
    },
    { cell: "Mis permisos", props: { width: 20 } },
    ...(hasDeleting ? [{ cell: "Estado", props: { width: 15 as const } }] : []),
    { cell: "" },
  ];

  const rows = (data ?? []).map((domain) => ({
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
        props: { modifier: "truncate" as const },
      },
      {
        cell: domain.description || "-",
        props: { modifier: "truncate" as const },
      },
      {
        cell: String(domain.permissions?.length ?? 0),
      },
      ...(hasDeleting
        ? [
            {
              cell: isDomainDeleting(domain) ? (
                <Label
                  color="orange"
                  isCompact
                  icon={<Spinner size="sm" aria-label="Eliminando" />}
                >
                  Eliminando…
                </Label>
              ) : (
                "Activo"
              ),
            },
          ]
        : []),
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Eliminar",
                onClick: () => setDeleteTarget(domain),
                // The row's own permissions: the list spans domains
                ...(isDomainDeleting(domain)
                  ? { isDisabled: true }
                  : domain.name === DEFAULT_DOMAIN
                    ? {
                        isAriaDisabled: true,
                        tooltipProps: {
                          content:
                            "El dominio predeterminado no se puede eliminar.",
                        },
                      }
                    : domain.permissions?.includes("xhandler.delete_domain")
                      ? {}
                      : domainDeniedProps("xhandler.delete_domain")),
              },
            ]}
            popperProps={{ position: "right" }}
          />
        ),
        props: { isActionCell: true },
      },
    ],
  }));

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="Aún no perteneces a ningún dominio"
        body="Crea un dominio o pide a un administrador de un dominio que te asigne un rol en él."
      />
    ),
  });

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
              Los dominios en los que tienes un rol y cuántos permisos te da
              cada uno.
            </Content>
          </FlexItem>
          <FlexItem>
            <Button variant="primary" onClick={() => setIsCreateOpen(true)}>
              Nuevo dominio
            </Button>
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        <DataView activeState={activeState}>
          <DataViewTable
            aria-label="Tabla de dominios"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
        </DataView>
      </PageSection>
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
      <CreateDomainModal
        isOpen={isCreateOpen}
        onClose={() => setIsCreateOpen(false)}
      />
    </>
  );
};
