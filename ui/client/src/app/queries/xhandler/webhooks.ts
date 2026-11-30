import type { UseQueryOptions } from "@tanstack/react-query";
import {
  keepPreviousData,
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
  useSuspenseQuery,
} from "@tanstack/react-query";

import {
  type CreateWebhook,
  createWebhook,
  deleteWebhook,
  type DeliveryView,
  getWebhook,
  listWebhookDeliveries,
  type ListWebhookDeliveriesData,
  listWebhooks,
  type PageDeliveryView,
  redeliverWebhook,
  testWebhook,
  type WebhookView,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const WebhooksQueryKey = "webhooks";

/**
 * Event types a subscription can ask for (DESIGN.md §12, `WebhookEvents`); a pattern may also be
 * `*` or end in `.*`.
 */
export const WEBHOOK_EVENT_TYPES = [
  "document.accepted",
  "document.rejected",
  "document.rejected_after_delivery",
  "document.exception",
  "document.voided",
  "document.void_rejected",
  "document.delayed",
  "conformity.objected",
] as const;

/** Delivery statuses (`DeliveryView.status`); the spec types it as a string. */
export const DELIVERY_STATUSES = ["pending", "delivered", "failed"] as const;

export type DeliveryStatus = (typeof DELIVERY_STATUSES)[number];

export const isDeliveryStatus = (value: string): value is DeliveryStatus =>
  (DELIVERY_STATUSES as readonly string[]).includes(value);

export type IWebhookDeliveryListParams = ListParams<ListWebhookDeliveriesData>;

export const webhookKeys = {
  all: () => [WebhooksQueryKey] as const,
  list: (domain: string) => [...webhookKeys.all(), domain, "list"] as const,
  detail: (domain: string, webhookId: string) =>
    [...webhookKeys.all(), domain, "detail", webhookId] as const,
  deliveries: (domain: string, webhookId: string) =>
    [...webhookKeys.all(), domain, "deliveries", webhookId] as const,

  deliveriesQuery: (
    domain: string,
    webhookId: string,
    params: IWebhookDeliveryListParams,
  ) => [...webhookKeys.deliveries(domain, webhookId), params] as const,
};

export const webhooksListQueryOptions = ({ domain }: { domain: string }) =>
  queryOptions<WebhookView[], XhandlerAxiosError>({
    queryKey: webhookKeys.list(domain),
    queryFn: async () =>
      (
        await listWebhooks({
          path: { domain },
          throwOnError: true,
        })
      ).data,
  });

/** `GET …/webhooks`: unpaged by the API (a domain has a few subscriptions), so it is read whole. */
export const useWebhooksListQuery = () => {
  const domain = useSelectedDomain();
  return useQuery({
    ...webhooksListQueryOptions({ domain }),
    enabled: !!domain,
  });
};

/** `GET …/webhooks/{id}`: one subscription (never its secret). */
export const webhookDetailQueryOptions = ({
  domain,
  webhookId,
}: {
  domain: string;
  webhookId: string;
}) =>
  queryOptions<WebhookView, XhandlerAxiosError>({
    queryKey: webhookKeys.detail(domain, webhookId),
    queryFn: async () =>
      (
        await getWebhook({
          path: { domain, webhookId },
          throwOnError: true,
        })
      ).data,
  });

export const useSuspenseWebhookQuery = ({
  webhookId,
}: {
  webhookId: string;
}) => {
  const domain = useSelectedDomain();
  return useSuspenseQuery(webhookDetailQueryOptions({ domain, webhookId }));
};

type DeliveryListOptions = Omit<
  UseQueryOptions<PageDeliveryView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const webhookDeliveriesQueryOptions = ({
  domain,
  webhookId,
  params,
  options,
}: {
  domain: string;
  webhookId: string;
  params: IWebhookDeliveryListParams;
  options?: DeliveryListOptions;
}) =>
  queryOptions<PageDeliveryView, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: webhookKeys.deliveriesQuery(domain, webhookId, params),
    queryFn: async () =>
      (
        await listWebhookDeliveries({
          path: { domain, webhookId },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useWebhookDeliveriesQuery = ({
  webhookId,
  params,
  options,
}: {
  webhookId: string;
  params: IWebhookDeliveryListParams;
  options?: DeliveryListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(
    webhookDeliveriesQueryOptions({ domain, webhookId, params, options }),
  );
};

export interface IWebhookCreateVariables {
  body: CreateWebhook;
  /** One per user intent, reused when the same submission is retried. */
  idempotencyKey: string;
}

/**
 * `POST …/webhooks` (admin): `201` with the secret, shown only in this answer. The replay of an
 * `Idempotency-Key` already used answers the same webhook without it (`secret` null).
 */
export const useWebhookCreateMutation = (
  options?: IMutationCallbacks<
    WebhookView,
    IWebhookCreateVariables,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<WebhookView, XhandlerAxiosError, IWebhookCreateVariables>({
    // The answer carries the secret: drop the mutation from the cache once unobserved.
    gcTime: 0,
    mutationFn: async ({ body, idempotencyKey }) =>
      (
        await createWebhook({
          path: { domain },
          body,
          headers: { "Idempotency-Key": idempotencyKey },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: webhookKeys.list(domain),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** `DELETE …/webhooks/{id}` (admin). */
export const useWebhookDeleteMutation = (
  options?: IMutationCallbacks<void, WebhookView, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, WebhookView>({
    mutationFn: async (webhook) => {
      await deleteWebhook({
        path: { domain, webhookId: webhook.id ?? "" },
        throwOnError: true,
      });
    },
    onSuccess: async (data, webhook) => {
      queryClient.removeQueries({
        queryKey: webhookKeys.detail(domain, webhook.id ?? ""),
      });
      await queryClient.invalidateQueries({
        queryKey: webhookKeys.list(domain),
      });
      await options?.onSuccess?.(data, webhook);
    },
    onError: options?.onError,
  });
};

/** `POST …/webhooks/{id}/test` (admin): queues a `webhook.test` delivery. */
export const useWebhookTestMutation = (
  options?: IMutationCallbacks<DeliveryView, WebhookView, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<DeliveryView, XhandlerAxiosError, WebhookView>({
    mutationFn: async (webhook) =>
      (
        await testWebhook({
          path: { domain, webhookId: webhook.id ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, webhook) => {
      await queryClient.invalidateQueries({
        queryKey: webhookKeys.deliveries(domain, webhook.id ?? ""),
      });
      await options?.onSuccess?.(data, webhook);
    },
    onError: options?.onError,
  });
};

/** `POST …/deliveries/{id}/redeliver` (operator): sends the delivery again. */
export const useWebhookRedeliverMutation = (
  webhookId: string,
  options?: IMutationCallbacks<DeliveryView, DeliveryView, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<DeliveryView, XhandlerAxiosError, DeliveryView>({
    mutationFn: async (delivery) =>
      (
        await redeliverWebhook({
          path: { domain, webhookId, deliveryId: delivery.id ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, delivery) => {
      await queryClient.invalidateQueries({
        queryKey: webhookKeys.deliveries(domain, webhookId),
      });
      await options?.onSuccess?.(data, delivery);
    },
    onError: options?.onError,
  });
};
