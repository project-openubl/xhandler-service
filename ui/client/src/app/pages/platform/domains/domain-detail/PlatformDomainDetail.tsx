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
import { GatedButton } from "@app/components/GatedButton";
import { PlatformAdminGate } from "@app/components/PlatformAdminGate";
import { RENDER_DATE_FORMAT, RENDER_DATETIME_FORMAT } from "@app/constants";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useAdminCancelDomainExitMutation,
  useAdminDomainCompaniesQuery,
  useAdminDomainSendingMutation,
  useAdminSetArchivePlanMutation,
  useAdminSetAuditHoldMutation,
  useSuspenseAdminDomainDetailQuery,
} from "@app/queries/xhandler-admin/domains";
import { getMutationErrorMessage } from "@app/utils/apiError";
import { domainStatusLabel } from "@app/utils/domainPresentation";

import { BulkRetryModal } from "./components/BulkRetryModal";
import { DomainCompaniesPanel } from "./components/DomainCompaniesPanel";
import { SuppressEmailModal } from "./components/SuppressEmailModal";
import {
  cancelExitUnavailable,
  type DomainAction,
  domainActionConfirmation,
} from "./domainActions";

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
  const auditHold = useAdminSetAuditHoldMutation(domain, {
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: data.audit_hold
          ? `Los datos de ${domainName} quedan retenidos por auditoría`
          : `Se quitó la retención por auditoría de ${domainName}`,
      }),
    onError: errorToast("No se pudo cambiar la retención por auditoría"),
  });
  const archivePlan = useAdminSetArchivePlanMutation(domain, {
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: data.archive_plan
          ? `${domainName} tiene ahora el plan de archivo`
          : `Se quitó el plan de archivo de ${domainName}`,
      }),
    onError: errorToast("No se pudo cambiar el plan de archivo"),
  });
  const cancelExit = useAdminCancelDomainExitMutation(domain, {
    onSuccess: () =>
      addNotification({
        variant: "success",
        title: `Se canceló la salida de ${domainName}`,
      }),
    onError: errorToast("No se pudo cancelar la salida"),
  });

  const runConfirmed = (action: DomainAction) => {
    switch (action) {
      case "hold":
      case "release":
        sending.mutate(action === "hold", closeConfirm);
        break;
      case "audit-hold-on":
      case "audit-hold-off":
        auditHold.mutate(action === "audit-hold-on", closeConfirm);
        break;
      case "archive-plan-on":
      case "archive-plan-off":
        archivePlan.mutate(action === "archive-plan-on", closeConfirm);
        break;
      case "cancel-exit":
        cancelExit.mutate(undefined, closeConfirm);
        break;
    }
  };

  const exitBlocked = cancelExitUnavailable(detail);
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
  const dataProtectionFields: { label: string; value: React.ReactNode }[] = [
    {
      label: "Retención por auditoría",
      value: detail.audit_hold ? "Sí" : "No",
    },
    { label: "Plan de archivo", value: detail.archive_plan ? "Sí" : "No" },
    {
      label: "Se eliminan sus datos",
      value: detail.delete_after
        ? formatDate(detail.delete_after, RENDER_DATE_FORMAT)
        : "Sin fecha",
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
              {detail.audit_hold ? (
                <Label isCompact color="purple">
                  Retenido por auditoría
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
            <Card>
              <CardTitle component="h2">Protección de datos</CardTitle>
              <CardBody>
                <Stack hasGutter>
                  <StackItem>
                    <DescriptionList
                      isHorizontal
                      aria-label="Protección de datos del dominio"
                    >
                      {dataProtectionFields.map(({ label, value }) => (
                        <DescriptionListGroup key={label}>
                          <DescriptionListTerm>{label}</DescriptionListTerm>
                          <DescriptionListDescription>
                            {value}
                          </DescriptionListDescription>
                        </DescriptionListGroup>
                      ))}
                    </DescriptionList>
                  </StackItem>
                  <StackItem>
                    <ActionList>
                      <ActionListGroup>
                        <ActionListItem>
                          <Button
                            variant="secondary"
                            onClick={() =>
                              setConfirmAction(
                                detail.audit_hold
                                  ? "audit-hold-off"
                                  : "audit-hold-on",
                              )
                            }
                          >
                            {detail.audit_hold
                              ? "Quitar retención por auditoría"
                              : "Retener por auditoría"}
                          </Button>
                        </ActionListItem>
                        <ActionListItem>
                          <Button
                            variant="secondary"
                            onClick={() =>
                              setConfirmAction(
                                detail.archive_plan
                                  ? "archive-plan-off"
                                  : "archive-plan-on",
                              )
                            }
                          >
                            {detail.archive_plan
                              ? "Quitar plan de archivo"
                              : "Activar plan de archivo"}
                          </Button>
                        </ActionListItem>
                        <ActionListItem>
                          <GatedButton
                            variant="secondary"
                            onClick={() => setConfirmAction("cancel-exit")}
                            isAriaDisabled={!!exitBlocked}
                            tooltipProps={
                              exitBlocked ? { content: exitBlocked } : undefined
                            }
                          >
                            Cancelar salida
                          </GatedButton>
                        </ActionListItem>
                      </ActionListGroup>
                    </ActionList>
                  </StackItem>
                </Stack>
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
          isConfirming={
            sending.isPending ||
            auditHold.isPending ||
            archivePlan.isPending ||
            cancelExit.isPending
          }
          onConfirm={() => runConfirmed(confirmAction)}
          onCancel={() => setConfirmAction(null)}
        />
      ) : null}
    </>
  );
};
