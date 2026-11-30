import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";

import {
  Breadcrumb,
  BreadcrumbItem,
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
  TabContentBody,
  Tabs,
  TabTitleText,
} from "@patternfly/react-core";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { PageHeaderActionsMenu } from "@app/components/PageHeaderActionsMenu";
import { RoleAssignmentsTab } from "@app/components/RoleAssignmentsTab";
import { RENDER_DATE_FORMAT, RENDER_DATETIME_FORMAT } from "@app/constants";
import { PersistentStateScopeProvider } from "@app/context/PersistentStateScope/PersistentStateScopeProvider";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentTab } from "@app/hooks/usePersistentTab";
import {
  useSuspenseUserDetailQuery,
  useUserActiveMutation,
} from "@app/queries/xhandler/users";
import { getMutationErrorMessage } from "@app/utils/apiError";
import { withCount } from "@app/utils/withCount";

import { UserGroupsTab } from "./components/UserGroupsTab";
import { USER_DETAIL_TABS } from "./userDetailState";

interface IUserDetailProps {
  userId: string;
}

/** One user: their data, groups and roles (ADR 0017). The identity itself lives in Keycloak. */
export const UserDetail: React.FC<IUserDetailProps> = ({ userId }) => {
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();
  const { data: user } = useSuspenseUserDetailQuery({ userId });
  const [isDeactivateOpen, setIsDeactivateOpen] = useState(false);
  const { tab, selectTab } = usePersistentTab({
    ...USER_DETAIL_TABS,
    storage: "url",
  });

  const setActive = useUserActiveMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: data.is_active
          ? `Se activó a ${data.username}`
          : `Se desactivó a ${data.username}`,
      }),
    onError: (error, { isActive }) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: isActive
            ? `No se pudo activar a ${user.username}`
            : `No se pudo desactivar a ${user.username}`,
        }),
      }),
  });

  const fields: { label: string; value: React.ReactNode }[] = [
    {
      label: "Nombre",
      value: [user.first_name, user.last_name].filter(Boolean).join(" ") || "-",
    },
    { label: "Correo", value: user.email || "-" },
    {
      label: "Estado",
      value: user.is_active ? (
        <Label isCompact color="green">
          Activo
        </Label>
      ) : (
        <Label isCompact color="grey">
          Inactivo
        </Label>
      ),
    },
    {
      label: "Fecha de alta",
      value: dayjs(user.date_joined).format(RENDER_DATE_FORMAT),
    },
    {
      label: "Último ingreso",
      value: user.last_login
        ? dayjs(user.last_login).format(RENDER_DATETIME_FORMAT)
        : "-",
    },
  ];

  return (
    <>
      <DocumentTitle title={`Usuario ${user.username}`} />
      <PageSection>
        <Breadcrumb>
          <BreadcrumbItem>
            <Link to="/administracion/usuarios">Usuarios</Link>
          </BreadcrumbItem>
          <BreadcrumbItem isActive>{user.username}</BreadcrumbItem>
        </Breadcrumb>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>{user.username}</Content>
            <Content component={ContentVariants.p}>
              Su identidad (nombre, correo, contraseña) se gestiona en Keycloak.
            </Content>
          </FlexItem>
          <FlexItem>
            <PageHeaderActionsMenu
              actions={[
                user.is_active
                  ? {
                      key: "deactivate",
                      dropdownItemProps: {
                        children: "Desactivar",
                        onClick: () => setIsDeactivateOpen(true),
                        ...disabledProps("xhandler.change_user"),
                      },
                    }
                  : {
                      key: "activate",
                      dropdownItemProps: {
                        children: "Activar",
                        onClick: () =>
                          setActive.mutate({ user, isActive: true }),
                        ...disabledProps("xhandler.change_user"),
                      },
                    },
              ]}
            />
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        <DescriptionList isHorizontal isCompact>
          {fields.map(({ label, value }) => (
            <DescriptionListGroup key={label}>
              <DescriptionListTerm>{label}</DescriptionListTerm>
              <DescriptionListDescription>{value}</DescriptionListDescription>
            </DescriptionListGroup>
          ))}
        </DescriptionList>
      </PageSection>
      <PageSection>
        <Tabs
          activeKey={tab}
          onSelect={(_event, key) => selectTab(key)}
          aria-label="Secciones del usuario"
          mountOnEnter
        >
          <Tab
            eventKey="grupos"
            title={
              <TabTitleText>
                {withCount("Grupos", user.groups.length)}
              </TabTitleText>
            }
          >
            <TabContentBody hasPadding>
              <UserGroupsTab user={user} />
            </TabContentBody>
          </Tab>
          <Tab
            eventKey="roles"
            title={
              <TabTitleText>{withCount("Roles", user.role_count)}</TabTitleText>
            }
          >
            <TabContentBody hasPadding>
              <PersistentStateScopeProvider prefix="roles">
                <RoleAssignmentsTab
                  kind="user"
                  id={user.id}
                  name={user.username}
                />
              </PersistentStateScopeProvider>
            </TabContentBody>
          </Tab>
        </Tabs>
      </PageSection>
      <ConfirmActionModal
        isOpen={isDeactivateOpen}
        title="¿Desactivar al usuario?"
        body={`${user.username} no podrá usar xhandler hasta que lo actives de nuevo; conserva sus grupos y roles.`}
        confirmLabel="Desactivar"
        isConfirming={setActive.isPending}
        onConfirm={() =>
          setActive.mutate(
            { user, isActive: false },
            { onSuccess: () => setIsDeactivateOpen(false) },
          )
        }
        onCancel={() => setIsDeactivateOpen(false)}
      />
    </>
  );
};
