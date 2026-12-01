import { useMeQuery } from "@app/queries/xhandler/me";
import {
  ADMIN_VIEW_PERMISSIONS,
  deniedProps,
  GLOBAL_PERMISSION_ACTIONS,
  type GlobalPermission,
  type IGateProps,
  SUPERUSER_ONLY,
} from "@app/utils/permissions";

/**
 * Whether `me` may: the superuser (`platform-admin`) may do anything; the superuser-only actions
 * need it; the others need the model-level permission (pulpcore's global role).
 */
export const hasGlobalPermission = ({
  me,
  permission,
}: {
  me: { is_platform_admin: boolean; permissions: readonly string[] };
  permission: GlobalPermission;
}): boolean =>
  me.is_platform_admin ||
  (!SUPERUSER_ONLY.has(permission) && me.permissions.includes(permission));

/**
 * The user's platform-wide identity and access permissions, from `GET /me` (ADR 0004, 0017).
 * Like the domain's, `can` is `true` until `me` loads; the server still enforces every call.
 */
export const useGlobalPermissions = ({
  enabled = true,
}: { enabled?: boolean } = {}) => {
  const { data: me, isSuccess } = useMeQuery({ options: { enabled } });

  const can = (permission: GlobalPermission): boolean =>
    !isSuccess || !me || hasGlobalPermission({ me, permission });

  const disabledProps = (permission: GlobalPermission): IGateProps =>
    can(permission) ? {} : deniedProps(GLOBAL_PERMISSION_ACTIONS[permission]);

  /** Whether the Administración section has anything to show (only once `me` loaded). */
  const canAdminister =
    isSuccess &&
    !!me &&
    ADMIN_VIEW_PERMISSIONS.some((permission) =>
      hasGlobalPermission({ me, permission }),
    );

  return { me, can, disabledProps, canAdminister };
};
