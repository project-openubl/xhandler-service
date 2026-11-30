import type React from "react";
import { useId, useState } from "react";
import { useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";
import { Link, useNavigate } from "@tanstack/react-router";

import {
  ActionGroup,
  Alert,
  Card,
  CardBody,
  CardTitle,
  Content,
  ContentVariants,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Form,
  PageSection,
  Spinner,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import type { Domain } from "@app/client/xhandler";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { ControlledTextField } from "@app/components/ControlledTextField";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainContextSelector } from "@app/components/DomainContextSelector";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { GatedButton } from "@app/components/GatedButton";
import { DEFAULT_DOMAIN } from "@app/constants";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useDomainDeleteMutation,
  useDomainDetailQuery,
  useDomainUpdateMutation,
} from "@app/queries/xhandler/domains";
import {
  useNotificationSettingsMutation,
  useNotificationSettingsQuery,
} from "@app/queries/xhandler/notifications";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";
import { getApiErrorKind, getMutationErrorMessage } from "@app/utils/apiError";
import { domainStatusLabel } from "@app/utils/domainPresentation";
import {
  DOMAIN_NAME_HELPER,
  domainSchema,
  type IDomainValues,
} from "@app/utils/domainSchema";

import { notificationEmailSchema } from "./notificationEmailSchema";

const permissionCount = (count: number) =>
  count === 1 ? "1 permiso" : `${count} permisos`;

/** The domain's data, its name and description, and its notification address. */
export const DomainSettings: React.FC = () => {
  const domainName = useSelectedDomain();
  const {
    data: domain,
    isLoading,
    error,
  } = useDomainDetailQuery({ domain: domainName });

  const domainBody = (() => {
    if (isLoading) return <Spinner aria-label="Cargando dominio" />;
    if (error || !domain) {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo cargar el dominio",
      });
      return (
        <Alert variant="danger" isInline title={message.title}>
          {message.description}
        </Alert>
      );
    }
    return (
      <DescriptionList
        aria-label="Datos del dominio"
        columnModifier={{ md: "2Col" }}
      >
        <DescriptionListGroup>
          <DescriptionListTerm>Nombre</DescriptionListTerm>
          <DescriptionListDescription>
            {domain.name ?? "-"}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>Descripción</DescriptionListTerm>
          <DescriptionListDescription>
            {domain.description || "-"}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>Estado</DescriptionListTerm>
          <DescriptionListDescription>
            {domainStatusLabel(domain.status)}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>Almacenamiento</DescriptionListTerm>
          <DescriptionListDescription>
            {domain.storage_class === "s3" && domain.storage_settings
              ? `S3: ${domain.storage_settings.bucket ?? "-"} en ${domain.storage_settings.endpoint ?? "-"} (${domain.storage_settings.region ?? "-"})`
              : "El de la instalación"}
          </DescriptionListDescription>
        </DescriptionListGroup>
        {domain.storage_class === "s3" ? (
          <DescriptionListGroup>
            <DescriptionListTerm>Descargas</DescriptionListTerm>
            <DescriptionListDescription>
              {domain.redirect_to_object_storage
                ? "Se descargan directamente del bucket, con un enlace temporal"
                : "Se descargan a través de la plataforma"}
            </DescriptionListDescription>
          </DescriptionListGroup>
        ) : null}
        <DescriptionListGroup>
          <DescriptionListTerm>Mis permisos</DescriptionListTerm>
          <DescriptionListDescription>
            {permissionCount(domain.permissions?.length ?? 0)}
          </DescriptionListDescription>
        </DescriptionListGroup>
      </DescriptionList>
    );
  })();

  return (
    <>
      <DocumentTitle title="Configuración del dominio" />
      <DomainContextSelector />
      <PageSection>
        <Content component={ContentVariants.h1}>
          Configuración del dominio
        </Content>
        <Content component={ContentVariants.p}>
          Los datos del dominio y a dónde llegan sus avisos.
        </Content>
      </PageSection>
      <PageSection>
        <Stack hasGutter>
          <StackItem>
            <Card>
              <CardTitle component="h2">Dominio</CardTitle>
              <CardBody>{domainBody}</CardBody>
            </Card>
          </StackItem>
          {domain ? (
            <StackItem>
              <DomainNameCard
                key={`${domain.name}/${domain.description ?? ""}`}
                name={domain.name ?? ""}
                description={domain.description ?? ""}
              />
            </StackItem>
          ) : null}
          <StackItem>
            <NotificationEmailCard />
          </StackItem>
          {domain ? (
            <StackItem>
              <DeleteDomainCard domain={domain} />
            </StackItem>
          ) : null}
        </Stack>
      </PageSection>
    </>
  );
};

interface IDomainNameCardProps {
  name: string;
  description: string;
}

/**
 * Renames the domain or changes its description (admin), asynchronously as Pulp: saving waits
 * for the update job. A rename moves every page to the new name, so it follows it (replacing the
 * address) and old links stop working.
 */
const DomainNameCard: React.FC<IDomainNameCardProps> = ({
  name,
  description,
}) => {
  const formId = useId();
  const isDefault = name === DEFAULT_DOMAIN;
  const navigate = useNavigate();
  const { addNotification } = useNotifications();
  const { disabledProps } = useDomainPermissions();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit, setError } = useForm<IDomainValues>({
    resolver: yupResolver(domainSchema),
    defaultValues: { name, description },
    mode: "onTouched",
  });

  const update = useDomainUpdateMutation({
    onSuccess: (data) => {
      addNotification({
        variant: "success",
        title:
          data.name && data.name !== name
            ? `El dominio ahora se llama ${data.name}`
            : "Se guardaron los datos del dominio",
      });
      if (data.name && data.name !== name) {
        useLastDomainStore.getState().setLastDomain(data.name);
        void navigate({
          to: "/dominios/$domain/configuracion",
          params: { domain: data.name },
          replace: true,
        });
      }
    },
    onError: (error) => {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo guardar el dominio",
      });
      // A taken name is the name field's problem: show it there
      if (getApiErrorKind(error) === "name_taken") {
        setError("name", { message: message.description });
        return;
      }
      setSubmitError(message);
    },
  });

  const onSubmit = handleSubmit((values) => {
    clearSubmitError();
    update.mutate({
      name: values.name,
      description: values.description || undefined,
    });
  });

  return (
    <Card>
      <CardTitle component="h2">Nombre y descripción</CardTitle>
      <CardBody>
        <Form id={formId} onSubmit={onSubmit} maxWidth="600px">
          <FormSubmitError error={submitError} />
          <ControlledTextField
            control={control}
            name="name"
            label="Nombre"
            isRequired
            autoComplete="off"
            // pulpcore's default domain can't be changed at all
            isDisabled={isDefault}
            helperText={
              isDefault
                ? "El dominio predeterminado no se puede modificar."
                : `${DOMAIN_NAME_HELPER} Si lo cambias, cambian las direcciones del dominio: los enlaces y marcadores con el nombre anterior dejan de funcionar.`
            }
          />
          <ControlledTextField
            control={control}
            name="description"
            label="Descripción"
            isDisabled={isDefault}
            helperText="Opcional."
          />
          <ActionGroup>
            <GatedButton
              type="submit"
              form={formId}
              isLoading={update.isPending}
              isDisabled={update.isPending}
              {...(isDefault
                ? {
                    isAriaDisabled: true,
                    tooltipProps: {
                      content:
                        "El dominio predeterminado no se puede modificar.",
                    },
                  }
                : disabledProps("xhandler.change_domain"))}
            >
              Guardar dominio
            </GatedButton>
          </ActionGroup>
        </Form>
      </CardBody>
    </Card>
  );
};

/** The notification address, loaded first so the form starts with it. */
const NotificationEmailCard: React.FC = () => {
  const { data, isLoading, error } = useNotificationSettingsQuery();

  const body = (() => {
    if (isLoading)
      return <Spinner aria-label="Cargando correo de notificaciones" />;
    if (error || !data) {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo cargar el correo de notificaciones",
      });
      return (
        <Alert variant="danger" isInline title={message.title}>
          {message.description}
        </Alert>
      );
    }
    return <NotificationEmailForm current={data.notification_email ?? ""} />;
  })();

  return (
    <Card>
      <CardTitle component="h2">Correo de notificaciones</CardTitle>
      <CardBody>{body}</CardBody>
    </Card>
  );
};

const NotificationEmailForm: React.FC<{ current: string }> = ({ current }) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { disabledProps } = useDomainPermissions();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit } = useForm({
    resolver: yupResolver(notificationEmailSchema),
    defaultValues: { notification_email: current },
    mode: "onTouched",
  });

  const save = useNotificationSettingsMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: data.notification_email
          ? `Los avisos llegarán a ${data.notification_email}`
          : "Se quitó el correo de notificaciones",
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo guardar el correo de notificaciones",
        }),
      ),
  });

  const onSubmit = handleSubmit(({ notification_email }) => {
    clearSubmitError();
    save.mutate({ notification_email: notification_email ?? "" });
  });

  return (
    <Form id={formId} onSubmit={onSubmit} maxWidth="600px">
      <FormSubmitError error={submitError} />
      <ControlledTextField
        control={control}
        name="notification_email"
        label="Correo"
        type="email"
        helperText="Déjalo vacío para quitarlo."
      />
      <ActionGroup>
        <GatedButton
          type="submit"
          form={formId}
          isLoading={save.isPending}
          isDisabled={save.isPending}
          {...disabledProps("xhandler.change_notification")}
        >
          Guardar
        </GatedButton>
      </ActionGroup>
    </Form>
  );
};

interface IDeleteDomainCardProps {
  domain: Domain;
}

/**
 * Deletes the domain for good (owners), as in Pulp: only once it has no companies (DESIGN.md
 * §6, §13). Exporting first is the user's call: nothing is kept.
 */
const DeleteDomainCard: React.FC<IDeleteDomainCardProps> = ({ domain }) => {
  const navigate = useNavigate();
  const { addNotification } = useNotifications();
  const { disabledProps } = useDomainPermissions();
  const [isOpen, setIsOpen] = useState(false);
  const name = domain.name ?? "";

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
      return navigate({ to: "/dominios", replace: true });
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

  return (
    <Card>
      <CardTitle component="h2">Eliminar dominio</CardTitle>
      <CardBody>
        <Stack hasGutter>
          <StackItem>
            <Content component={ContentVariants.p}>
              Elimina el dominio para siempre, con sus datos, accesos y
              archivos. Solo se puede eliminar un dominio sin empresas:
              elimínelas primero. Si necesitas conservar sus comprobantes,
              descarga antes una{" "}
              <Link
                to="/dominios/$domain/exportaciones"
                params={{ domain: name }}
              >
                exportación
              </Link>
              .
            </Content>
          </StackItem>
          <StackItem>
            <GatedButton
              variant="secondary"
              onClick={() => setIsOpen(true)}
              {...(name === DEFAULT_DOMAIN
                ? {
                    isAriaDisabled: true,
                    tooltipProps: {
                      content:
                        "El dominio predeterminado no se puede eliminar.",
                    },
                  }
                : disabledProps("xhandler.delete_domain"))}
            >
              Eliminar dominio
            </GatedButton>
          </StackItem>
        </Stack>
      </CardBody>
      <ConfirmActionModal
        isOpen={isOpen}
        title="¿Eliminar el dominio?"
        titleIconVariant="warning"
        body="Se borran sus datos, accesos y archivos, y su nombre queda libre. No se puede deshacer."
        confirmText={name}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteDomain.isPending}
        // Success navigates away; on error the dialog stays open for a retry
        onConfirm={() => deleteDomain.mutate(domain)}
        onCancel={() => setIsOpen(false)}
      />
    </Card>
  );
};
