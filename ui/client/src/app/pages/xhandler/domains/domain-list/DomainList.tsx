import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";

import {
  Button,
  Content,
  ContentVariants,
  Flex,
  FlexItem,
  PageSection,
} from "@patternfly/react-core";
import { DataView, DataViewTable } from "@patternfly/react-data-view";

import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { DOMAIN_ROLE_LABELS, type DomainRole } from "@app/hooks/useDomainRole";
import { useMyDomainsQuery } from "@app/queries/xhandler/domains";
import type { DataViewTh } from "@app/utils/dataViewTypes";

import { CreateDomainModal } from "./components/CreateDomainModal";

/**
 * The domains the user belongs to, the top of domain → company (ADR 0002). The API answers
 * every membership at once (unpaged), so the table doesn't page. Anyone can create their own
 * domain from here (ADR 0011).
 */
export const DomainList: React.FC = () => {
  const { data, isLoading, error } = useMyDomainsQuery();
  const [isCreateOpen, setIsCreateOpen] = useState(false);

  const columns: DataViewTh[] = [
    { cell: "Dominio", props: { width: 30 } },
    { cell: "Descripción", props: { width: 50 } },
    { cell: "Mi rol", props: { width: 20 } },
  ];

  const rows = (data ?? []).map((domain) => ({
    id: domain.id ?? domain.name ?? "",
    row: [
      {
        cell: domain.name ? (
          <Link
            to="/dominios/$domain/empresas"
            params={{ domain: domain.name }}
          >
            {domain.name}
          </Link>
        ) : (
          "-"
        ),
        props: { modifier: "truncate" as const },
      },
      {
        cell: domain.description || "-",
        props: { modifier: "truncate" as const },
      },
      {
        cell: DOMAIN_ROLE_LABELS[domain.role as DomainRole] ?? domain.role,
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
        body="Crea un dominio o pide a un administrador de un dominio que te invite."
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
              Los dominios a los que perteneces y tu rol en cada uno.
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
      <CreateDomainModal
        isOpen={isCreateOpen}
        onClose={() => setIsCreateOpen(false)}
      />
    </>
  );
};
