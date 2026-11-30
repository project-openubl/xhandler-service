import type React from "react";
import { useState } from "react";

import dayjs from "dayjs";

import {
  ActionList,
  ActionListGroup,
  ActionListItem,
  Button,
  Card,
  CardBody,
  CardTitle,
  Content,
  ContentVariants,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Flex,
  FlexItem,
  Label,
  LabelGroup,
  PageSection,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { PlatformAdminGate } from "@app/components/PlatformAdminGate";
import { RENDER_DATETIME_FORMAT } from "@app/constants";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useAdminDomainCompaniesQuery,
  useAdminDomainSendingMutation,
  useSuspenseAdminDomainDetailQuery,
} from "@app/queries/xhandler-admin/domains";
import { getMutationErrorMessage } from "@app/utils/apiError";
import { domainStatusLabel } from "@app/utils/domainPresentation";

import { BulkRetryModal } from "./components/BulkRetryModal";
import { DomainCompaniesPanel } from "./components/DomainCompaniesPanel";
import { SuppressEmailModal } from "./components/SuppressEmailModal";
import { type DomainAction, domainActionConfirmation } from "./domainActions";

interface IPlatformDomainDetailProps {
  domain: string;
}

type OpenModal = "retry" | "suppress" | null;

const formatDate = (value: string | undefined, format: string) =>
  value ? dayjs(value).format(format) : "-";

/** One domain as the platform sees it, with the platform's switches (ADR 0012). */
export const PlatformDomainDetail: React.FC<IPlatformDomainDetailProps> = ({
  domain,
}) => (
  <PlatformAdminGate>
    <PlatformDomainDetailContent domain={domain} />
  </PlatformAdminGate>
);

const PlatformDomainDetailContent: React.FC<IPlatformDomainDetailProps> = ({
  domain,
}) => {
  const { addNotification } = useNotifications();
  const { data: detail } = useSuspenseAdminDomainDetailQuery({ domain });
  const domainName = detail.name ?? "el dominio";
  const [openModal, setOpenModal] = useState<OpenModal>(null);
  const [confirmAction, setConfirmAction] = useState<DomainAction | null>(null);
  const [isCompaniesShown, setIsCompaniesShown] = useState(false);
  const companies = useAdminDomainCompaniesQuery({
    domain,
    options: { enabled: isCompaniesShown },
  });

  const errorToast = (fallback: string) => (error: unknown) =>
    addNotification({
      variant: "danger",
      ...getMutationErrorMessage({ error, fallback }),
    });
  const closeConfirm = { onSuccess: () => setConfirmAction(null) };

  const sending = useAdminDomainSendingMutation(domain, {
    onSuccess: (_data, hold) =>
      addNotification({
        variant: "success",
        title: hold
          ? `Se pausaron los envíos de ${domainName}`
          : `Se reanudaron los envíos de ${domainName}`,
      }),
    onError: errorToast("No se pudieron cambiar los envíos del dominio"),
  });
  const runConfirmed = (action: DomainAction) => {
    switch (action) {
      case "hold":
      case "release":
        sending.mutate(action === "hold", closeConfirm);
        break;
    }
  };

  const confirmation = confirmAction
    ? domainActionConfirmation({ action: confirmAction, domainName })
    : null;

  const fields: { label: string; value: React.ReactNode }[] = [
    { label: "Nombre", value: <code>{detail.name}</code> },
    { label: "Descripción", value: detail.description || "-" },
    { label: "Identificador", value: <code>{detail.id}</code> },
    { label: "Estado", value: domainStatusLabel(detail.status) },
    {
      label: "Empresas",
      value: (detail.companies ?? 0).toLocaleString("es-PE"),
    },
    {
      label: "Creado",
      value: formatDate(detail.created_at, RENDER_DATETIME_FORMAT),
    },
    { label: "Creado por", value: detail.created_by ?? "-" },
    {
      label: "Envíos a SUNAT",
      value: detail.sending_paused ? "Pausados" : "Activos",
    },
  ];
  return (
    <>
      <DocumentTitle title={detail.name} />
      <PageSection>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsFlexStart" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>{detail.name}</Content>
            <LabelGroup>
              <Label isCompact>{domainStatusLabel(detail.status)}</Label>
              {detail.sending_paused ? (
                <Label isCompact color="orange">
                  Envíos pausados
                </Label>
              ) : null}
            </LabelGroup>
          </FlexItem>
          <FlexItem>
            <ActionList>
              <ActionListGroup>
                <ActionListItem>
                  <Button
                    variant="secondary"
                    onClick={() =>
                      setConfirmAction(
                        detail.sending_paused ? "release" : "hold",
                      )
                    }
                  >
                    {detail.sending_paused
                      ? "Reanudar envíos"
                      : "Pausar envíos"}
                  </Button>
                </ActionListItem>
                <ActionListItem>
                  <Button
                    variant="secondary"
                    onClick={() => setOpenModal("retry")}
                  >
                    Reintentar envíos
                  </Button>
                </ActionListItem>
                <ActionListItem>
                  <Button
                    variant="secondary"
                    onClick={() => setOpenModal("suppress")}
                  >
                    Suprimir correo
                  </Button>
                </ActionListItem>
              </ActionListGroup>
            </ActionList>
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        <Stack hasGutter>
          <StackItem>
            <Card>
              <CardTitle component="h2">Datos</CardTitle>
              <CardBody>
                <DescriptionList
                  isHorizontal
                  columnModifier={{ default: "2Col" }}
                  aria-label="Datos del dominio"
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
          <StackItem>
            <DomainCompaniesPanel
              domain={domain}
              domainName={domainName}
              isShown={isCompaniesShown}
              onShow={() => setIsCompaniesShown(true)}
              companies={companies.data}
              isLoading={companies.isLoading}
              error={companies.error}
            />
          </StackItem>
        </Stack>
      </PageSection>
      {openModal === "retry" ? (
        <BulkRetryModal
          domain={detail}
          companies={companies.data}
          onClose={() => setOpenModal(null)}
        />
      ) : null}
      {openModal === "suppress" ? (
        <SuppressEmailModal
          domain={detail}
          onClose={() => setOpenModal(null)}
        />
      ) : null}
      {confirmAction && confirmation ? (
        <ConfirmActionModal
          isOpen
          title={confirmation.title}
          body={confirmation.body}
          confirmLabel={confirmation.confirmLabel}
          cancelLabel="Volver"
          confirmVariant="primary"
          titleIconVariant="warning"
          isConfirming={sending.isPending}
          onConfirm={() => runConfirmed(confirmAction)}
          onCancel={() => setConfirmAction(null)}
        />
      ) : null}
    </>
  );
};
