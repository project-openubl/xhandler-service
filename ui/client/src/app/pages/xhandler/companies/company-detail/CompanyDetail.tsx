import type React from "react";
import { useState } from "react";

import { Link, useNavigate } from "@tanstack/react-router";
import dayjs from "dayjs";

import {
  Breadcrumb,
  BreadcrumbItem,
  Card,
  CardBody,
  Content,
  ContentVariants,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Flex,
  FlexItem,
  Label,
  PageSection,
  Tab,
  Tabs,
  TabTitleText,
} from "@patternfly/react-core";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { GatedButton } from "@app/components/GatedButton";
import { PageHeaderActionsMenu } from "@app/components/PageHeaderActionsMenu";
import { SunatEnvLabel } from "@app/components/SunatEnvLabel";
import { RENDER_DATETIME_FORMAT } from "@app/constants";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentTab } from "@app/hooks/usePersistentTab";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { useTaskReporter } from "@app/hooks/useTaskReporter";
import {
  useCompanyActivateMutation,
  useCompanyDeactivateMutation,
  useCompanyDeleteMutation,
  useCompanyVerifyMutation,
  useSuspenseCompanyDetailQuery,
} from "@app/queries/xhandler/companies";
import { useSendingHoldsListQuery } from "@app/queries/xhandler/sendingHolds";
import { getMutationErrorMessage } from "@app/utils/apiError";

import {
  COMPANY_DETAIL_TABS,
  type CompanyDetailTab,
} from "./companyDetailState";
import { CertificatePanel } from "./components/CertificatePanel";
import { CompanySettingsForm } from "./components/CompanySettingsForm";
import { CredentialsPanel } from "./components/CredentialsPanel";
import { EnvironmentModal } from "./components/EnvironmentModal";
import { LogoUploadModal } from "./components/LogoUploadModal";
import { SeriesPanel } from "./components/SeriesPanel";

interface ICompanyDetailProps {
  companyId: string;
}

const EMISSION_MODE_LABELS: Record<string, string> = {
  software: "Sistema del contribuyente (certificado propio)",
  pse: "PSE (firma la plataforma)",
};

const TAB_TITLES: Record<CompanyDetailTab, string> = {
  resumen: "Resumen",
  configuracion: "Configuración",
  certificado: "Certificado",
  series: "Series",
  credenciales: "Credenciales",
};

/** One company (RUC) of the domain in the URL: the bottom of domain → company. */
export const CompanyDetail: React.FC<ICompanyDetailProps> = ({ companyId }) => {
  const domain = useSelectedDomain();
  const { addNotification } = useNotifications();
  const { reportStarted } = useTaskReporter();
  const { disabledProps } = useDomainPermissions();
  const { data: company } = useSuspenseCompanyDetailQuery({ companyId });
  const title = company.razon_social || company.ruc || companyId;
  const { tab, selectTab } = usePersistentTab({
    ...COMPANY_DETAIL_TABS,
    storage: "url",
  });
  const [isEnvironmentOpen, setIsEnvironmentOpen] = useState(false);
  const [isLogoOpen, setIsLogoOpen] = useState(false);
  const [isDeactivateOpen, setIsDeactivateOpen] = useState(false);
  const [isDeleteOpen, setIsDeleteOpen] = useState(false);
  const navigate = useNavigate();
  const isActive = company.active !== false;

  const deactivate = useCompanyDeactivateMutation(companyId, {
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se desactivó la empresa ${data.ruc ?? ""}`.trim(),
      }),
    onError: (error) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: "No se pudo desactivar la empresa",
        }),
      }),
  });
  const activate = useCompanyActivateMutation(companyId, {
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se reactivó la empresa ${data.ruc ?? ""}`.trim(),
      }),
    onError: (error) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: "No se pudo reactivar la empresa",
        }),
      }),
  });
  const deleteCompany = useCompanyDeleteMutation({
    onSuccess: (response, deleted) => {
      reportStarted({
        response,
        title: `Se está eliminando la empresa ${deleted.ruc ?? ""}`.trim(),
      });
      return navigate({ to: "/dominios/$domain/empresas", params: { domain } });
    },
    onError: (error, deleted) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback:
            `No se pudo eliminar la empresa ${deleted.ruc ?? ""}`.trim(),
        }),
      }),
  });

  const verify = useCompanyVerifyMutation(companyId, {
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se verificó el RUC ${data.ruc ?? ""}`.trim(),
      }),
    onError: (error) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: "No se pudo verificar el RUC",
        }),
      }),
  });

  // Paused by a hold of the whole domain or of this company (sending holds)
  const holds = useSendingHoldsListQuery({
    params: {
      limit: 1,
      q: `company__isnull=true OR company=${companyId}`,
    },
  });
  const isSendingHeld = (holds.data?.count ?? 0) > 0;

  const fields: { label: string; value: React.ReactNode }[] = [
    { label: "RUC", value: company.ruc ?? "-" },
    {
      label: "Estado",
      value: isActive ? "Activa" : "Desactivada: no emite comprobantes",
    },
    { label: "Razón social", value: company.razon_social ?? "-" },
    { label: "Nombre comercial", value: company.nombre_comercial || "-" },
    { label: "Dirección", value: company.direccion || "-" },
    { label: "Correo", value: company.email || "-" },
    {
      label: "Ambiente SUNAT",
      value: <SunatEnvLabel sunatEnv={company.sunat_env} />,
    },
    {
      label: "Modo de emisión",
      value:
        EMISSION_MODE_LABELS[company.emission_mode ?? ""] ??
        company.emission_mode ??
        "-",
    },
    {
      label: "RUC verificado",
      value: company.ruc_verified_at
        ? dayjs(company.ruc_verified_at).format(RENDER_DATETIME_FORMAT)
        : "Sin verificar",
    },
    {
      label: "Envío a SUNAT",
      // Without view_sendinghold the holds can't be read: unknown, not "Activo"
      value: holds.isError ? "-" : isSendingHeld ? "En pausa" : "Activo",
    },
    { label: "Logo", value: company.has_logo ? "Cargado" : "Sin logo" },
  ];

  return (
    <>
      <DocumentTitle title={title} />
      <PageSection>
        <Breadcrumb>
          <BreadcrumbItem>
            <Link to="/dominios">Dominios</Link>
          </BreadcrumbItem>
          <BreadcrumbItem>
            <Link to="/dominios/$domain/empresas" params={{ domain }}>
              Empresas
            </Link>
          </BreadcrumbItem>
          <BreadcrumbItem isActive>{company.ruc}</BreadcrumbItem>
        </Breadcrumb>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>{title}</Content>
            <Flex spaceItems={{ default: "spaceItemsSm" }}>
              <SunatEnvLabel sunatEnv={company.sunat_env} />
              {isActive ? null : (
                <Label color="grey" isCompact>
                  Desactivada
                </Label>
              )}
              {company.ruc_verified_at ? (
                <Label color="green" isCompact>
                  RUC verificado
                </Label>
              ) : (
                <Label color="orange" isCompact>
                  RUC sin verificar
                </Label>
              )}
            </Flex>
          </FlexItem>
          <FlexItem>
            <Flex spaceItems={{ default: "spaceItemsSm" }}>
              <GatedButton
                variant="secondary"
                onClick={() => verify.mutate()}
                isLoading={verify.isPending}
                isDisabled={verify.isPending}
                {...disabledProps("xhandler.change_company")}
              >
                Verificar RUC
              </GatedButton>
              <GatedButton
                variant="secondary"
                onClick={() => setIsEnvironmentOpen(true)}
                {...disabledProps("xhandler.change_company")}
              >
                Cambiar ambiente
              </GatedButton>
              <GatedButton
                variant="secondary"
                onClick={() => setIsLogoOpen(true)}
                {...disabledProps("xhandler.change_company")}
              >
                Subir logo
              </GatedButton>
              <PageHeaderActionsMenu
                actions={[
                  isActive
                    ? {
                        key: "deactivate",
                        dropdownItemProps: {
                          children: "Desactivar",
                          onClick: () => setIsDeactivateOpen(true),
                          ...disabledProps("xhandler.change_company"),
                        },
                      }
                    : {
                        key: "activate",
                        dropdownItemProps: {
                          children: "Reactivar",
                          onClick: () => activate.mutate(),
                          isDisabled: activate.isPending,
                          ...disabledProps("xhandler.change_company"),
                        },
                      },
                  {
                    key: "delete",
                    dropdownItemProps: {
                      children: "Eliminar",
                      onClick: () => setIsDeleteOpen(true),
                      ...disabledProps("xhandler.delete_company"),
                    },
                  },
                ]}
              />
            </Flex>
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        <Tabs
          activeKey={tab}
          onSelect={(_event, key) => selectTab(key)}
          aria-label="Secciones de la empresa"
          mountOnEnter
          unmountOnExit
        >
          <Tab
            eventKey="resumen"
            title={<TabTitleText>{TAB_TITLES.resumen}</TabTitleText>}
          >
            <Card>
              <CardBody>
                <DescriptionList
                  aria-label="Datos de la empresa"
                  columnModifier={{ md: "2Col" }}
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
          </Tab>
          <Tab
            eventKey="configuracion"
            title={<TabTitleText>{TAB_TITLES.configuracion}</TabTitleText>}
          >
            <CompanySettingsForm company={company} />
          </Tab>
          <Tab
            eventKey="certificado"
            title={<TabTitleText>{TAB_TITLES.certificado}</TabTitleText>}
          >
            <CertificatePanel companyId={companyId} companyRuc={company.ruc} />
          </Tab>
          <Tab
            eventKey="series"
            title={<TabTitleText>{TAB_TITLES.series}</TabTitleText>}
          >
            <SeriesPanel companyId={companyId} sunatEnv={company.sunat_env} />
          </Tab>
          <Tab
            eventKey="credenciales"
            title={<TabTitleText>{TAB_TITLES.credenciales}</TabTitleText>}
          >
            <CredentialsPanel companyId={companyId} />
          </Tab>
        </Tabs>
      </PageSection>

      <EnvironmentModal
        isOpen={isEnvironmentOpen}
        company={company}
        onClose={() => setIsEnvironmentOpen(false)}
      />
      <ConfirmActionModal
        isOpen={isDeactivateOpen}
        title="¿Desactivar la empresa?"
        body="No podrá emitir comprobantes hasta que la reactive. Sus comprobantes se conservan y los pendientes siguen enviándose a SUNAT."
        confirmLabel="Desactivar"
        confirmVariant="primary"
        isConfirming={deactivate.isPending}
        onConfirm={() =>
          deactivate.mutate(undefined, {
            onSuccess: () => setIsDeactivateOpen(false),
          })
        }
        onCancel={() => setIsDeactivateOpen(false)}
      />
      <ConfirmActionModal
        isOpen={isDeleteOpen}
        title="¿Eliminar la empresa?"
        titleIconVariant="warning"
        body="Se borran para siempre la empresa y todos sus comprobantes, recepciones, reportes, borradores, series, credenciales y archivos. No se puede deshacer: exporte antes los datos del dominio si los necesita. Si solo quiere que deje de emitir, desactívela."
        confirmText={company.ruc ?? ""}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteCompany.isPending}
        // Success navigates away; on error the dialog stays open for a retry
        onConfirm={() => deleteCompany.mutate(company)}
        onCancel={() => setIsDeleteOpen(false)}
      />
      <LogoUploadModal
        isOpen={isLogoOpen}
        companyId={companyId}
        onClose={() => setIsLogoOpen(false)}
      />
    </>
  );
};
