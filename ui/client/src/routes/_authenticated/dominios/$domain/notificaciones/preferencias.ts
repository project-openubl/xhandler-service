import { createFileRoute } from "@tanstack/react-router";

import { NotificationPreferences } from "@app/pages/xhandler/notifications/notification-preferences/NotificationPreferences";

export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/notificaciones/preferencias",
)({
  component: NotificationPreferences,
});
