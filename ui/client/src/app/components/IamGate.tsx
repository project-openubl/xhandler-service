import type React from "react";

import { PageSection } from "@patternfly/react-core";

import { UnauthorizedState } from "@app/components/UnauthorizedState";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import type { GlobalPermission } from "@app/utils/permissions";

interface IIamGateProps {
  /** The global permission the page's list needs (`xhandler.view_user`, …). */
  permission: GlobalPermission;
  /** Why the page is closed, shown in the unauthorized state. */
  description: string;
  children: React.ReactNode;
}

/**
 * Renders an Administración page only with its global permission (platform admins hold them
 * all), else the unauthorized state (ADR 0017). Display only: the API checks every call.
 */
export const IamGate: React.FC<IIamGateProps> = ({
  permission,
  description,
  children,
}) => {
  const { can } = useGlobalPermissions();
  if (!can(permission)) {
    return (
      <PageSection>
        <UnauthorizedState description={description} />
      </PageSection>
    );
  }
  return <>{children}</>;
};
