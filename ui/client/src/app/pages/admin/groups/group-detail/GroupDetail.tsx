import type React from "react";
import { useState } from "react";

import { Link, useNavigate } from "@tanstack/react-router";

import {
  Breadcrumb,
  BreadcrumbItem,
  Content,
  ContentVariants,
  Flex,
  FlexItem,
  PageSection,
  Tab,
  TabContentBody,
  Tabs,
  TabTitleText,
} from "@patternfly/react-core";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { GroupModal } from "@app/components/GroupModal";
import { PageHeaderActionsMenu } from "@app/components/PageHeaderActionsMenu";
import { RoleAssignmentsTab } from "@app/components/RoleAssignmentsTab";
import { PersistentStateScopeProvider } from "@app/context/PersistentStateScope/PersistentStateScopeProvider";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentTab } from "@app/hooks/usePersistentTab";
import {
  useGroupDeleteMutation,
  useSuspenseGroupDetailQuery,
} from "@app/queries/xhandler/groups";
import { getMutationErrorMessage } from "@app/utils/apiError";
import { withCount } from "@app/utils/withCount";

import { GroupUsersTab } from "./components/GroupUsersTab";
import { GROUP_DETAIL_TABS } from "./groupDetailState";

interface IGroupDetailProps {
  groupId: string;
}

/** One group: its users and its roles (ADR 0017). */
export const GroupDetail: React.FC<IGroupDetailProps> = ({ groupId }) => {
  const navigate = useNavigate();
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();
  const { data: group } = useSuspenseGroupDetailQuery({ groupId });
  const [isRenameOpen, setIsRenameOpen] = useState(false);
  const [isDeleteOpen, setIsDeleteOpen] = useState(false);
  const { tab, selectTab } = usePersistentTab({
    ...GROUP_DETAIL_TABS,
    storage: "url",
  });

  const deleteGroup = useGroupDeleteMutation({
    onSuccess: (_data, deleted) => {
      addNotification({
        variant: "success",
        title: `Se eliminó el grupo ${deleted.name}`,
      });
      return navigate({ to: "/administracion/grupos" });
    },
    onError: (error, deleted) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: `No se pudo eliminar el grupo ${deleted.name}`,
        }),
      }),
  });

  return (
    <>
      <DocumentTitle title={`Grupo ${group.name}`} />
      <PageSection>
        <Breadcrumb>
          <BreadcrumbItem>
            <Link to="/administracion/grupos">Grupos</Link>
          </BreadcrumbItem>
          <BreadcrumbItem isActive>{group.name}</BreadcrumbItem>
        </Breadcrumb>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>{group.name}</Content>
            <Content component={ContentVariants.p}>
              Sus usuarios reciben los roles del grupo.
            </Content>
          </FlexItem>
          <FlexItem>
            <PageHeaderActionsMenu
              actions={[
                {
                  key: "rename",
                  dropdownItemProps: {
                    children: "Renombrar",
                    onClick: () => setIsRenameOpen(true),
                    ...disabledProps("xhandler.change_group"),
                  },
                },
                {
                  key: "delete",
                  dropdownItemProps: {
                    children: "Eliminar",
                    onClick: () => setIsDeleteOpen(true),
                    ...disabledProps("xhandler.delete_group"),
                  },
                },
              ]}
            />
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        <Tabs
          activeKey={tab}
          onSelect={(_event, key) => selectTab(key)}
          aria-label="Secciones del grupo"
          mountOnEnter
        >
          <Tab
            eventKey="usuarios"
            title={
              <TabTitleText>
                {withCount("Usuarios", group.user_count)}
              </TabTitleText>
            }
          >
            <TabContentBody hasPadding>
              <PersistentStateScopeProvider prefix="usuarios">
                <GroupUsersTab group={group} />
              </PersistentStateScopeProvider>
            </TabContentBody>
          </Tab>
          <Tab
            eventKey="roles"
            title={
              <TabTitleText>
                {withCount("Roles", group.role_count)}
              </TabTitleText>
            }
          >
            <TabContentBody hasPadding>
              <PersistentStateScopeProvider prefix="roles">
                <RoleAssignmentsTab
                  kind="group"
                  id={group.id}
                  name={group.name}
                />
              </PersistentStateScopeProvider>
            </TabContentBody>
          </Tab>
        </Tabs>
      </PageSection>
      <GroupModal
        isOpen={isRenameOpen}
        group={group}
        onClose={() => setIsRenameOpen(false)}
      />
      <ConfirmActionModal
        isOpen={isDeleteOpen}
        title="¿Eliminar el grupo?"
        body={`Sus usuarios pierden los roles que les daba ${group.name}. No se puede deshacer.`}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteGroup.isPending}
        // Success navigates away; on error the dialog stays open for a retry
        onConfirm={() => deleteGroup.mutate(group)}
        onCancel={() => setIsDeleteOpen(false)}
      />
    </>
  );
};
