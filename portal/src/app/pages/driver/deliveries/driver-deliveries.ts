import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import Swal from 'sweetalert2';
import { ImageSlider } from '../../../shared/image-slider/image-slider';
import { Skeleton } from '../../../shared/skeleton/skeleton';
import { ChatApiService } from '../../../core/chat/chat-api.service';
import { DriverOrderResponse } from '../../../core/driver/driver.models';
import { DriverService } from '../../../core/driver/driver.service';
import { PresenceStore } from '../../../core/presence/presence.store';
import { StopDetailResponse } from '../../../core/models/order-shared.models';
import {
  formatDateTime,
  formatDeliveryStatus,
  formatOrderStatus,
  formatSchedule,
  formatZar,
} from '../../../shared/format/format.util';
import { isUnauthorized, problemDetailMessage } from '../../../core/http/problem-detail';
import { ToastService } from '../../../core/toast/toast.service';

interface StopView {
  contact: string;
  phone: string;
  address: string;
  note: string;
}

interface DeliveryCard {
  id: number;
  code: string;
  customerName: string;
  customerPhone: string;
  paymentStatus: string;
  deliveryStatus: string;
  deliveryBadgeClass: string;
  isCompleted: boolean;
  packageType: string;
  weight: string;
  total: string;
  pickup: string;
  delivery: string;
  note: string;
  pickupStop: StopView;
  deliveryStop: StopView;
  images: string[];
  completedAt: string;
  chatOnline: boolean;
}

function orDash(value: string | null | undefined): string {
  return value && value.trim().length > 0 ? value : '—';
}

function stopView(stop: StopDetailResponse | null): StopView {
  return {
    contact: orDash(stop?.name),
    phone: orDash(stop?.phone),
    address: orDash(stop?.address),
    note: orDash(stop?.note),
  };
}

function formatWeight(weight: number | null): string {
  if (weight === null || weight === undefined || !Number.isFinite(weight)) return '—';
  return `${weight} kg`;
}

function badgeClassForStatus(status: string): string {
  return status === 'completed' ? 'badge badge-completed' : 'badge badge-pending';
}

@Component({
  selector: 'app-driver-deliveries',
  imports: [ImageSlider, Skeleton],
  templateUrl: './driver-deliveries.html',
  styleUrl: './driver-deliveries.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DriverDeliveries implements OnInit {
  private readonly driverService = inject(DriverService);
  private readonly chatApi = inject(ChatApiService);
  private readonly chatStore = inject(PresenceStore);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly orders = signal<DriverOrderResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal(false);
  protected readonly completingId = signal<number | null>(null);
  protected readonly chatPendingId = signal<number | null>(null);
  protected readonly skeletonCards = [0, 1];

  private confirming = false;
  private destroyed = false;

  protected readonly cards = computed<DeliveryCard[]>(() =>
    this.orders().map((order) => ({
      id: order.id,
      code: order.code,
      customerName: orDash(order.customerName),
      customerPhone: orDash(order.customerPhone),
      paymentStatus: formatOrderStatus(order.status),
      deliveryStatus: formatDeliveryStatus(order.deliveryStatus),
      deliveryBadgeClass: badgeClassForStatus(order.deliveryStatus),
      isCompleted: order.deliveryStatus === 'completed',
      packageType: orDash(order.packageTypeName),
      weight: formatWeight(order.weight),
      total: formatZar(order.total),
      pickup: formatSchedule(order.pickupDate, order.pickupTime),
      delivery: formatSchedule(order.deliveryDate, order.deliveryTime),
      note: orDash(order.note),
      pickupStop: stopView(order.pickupStop),
      deliveryStop: stopView(order.deliveryStop),
      images: order.images,
      completedAt: formatDateTime(order.completedAt),
      chatOnline: this.chatStore
        .roomsForOrder(order.id)
        .some((conversation) => this.chatStore.isOnline(conversation.counterpart.userId)),
    })),
  );

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
    });
  }

  ngOnInit(): void {
    this.loadOrders();
  }

  protected loadOrders(): void {
    this.loading.set(true);
    this.error.set(false);
    this.driverService
      .getOrders()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (orders) => {
          this.orders.set(this.sortOrders(orders));
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.loading.set(false);
          if (isUnauthorized(error)) return;
          this.error.set(true);
          this.orders.set([]);
          this.toast.error(
            problemDetailMessage(error, 'Could not load deliveries. Please try again.'),
          );
        },
      });
  }

  protected openChat(id: number): void {
    if (this.chatPendingId() !== null) return;
    this.chatPendingId.set(id);
    this.chatApi
      .createRoom(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (room) => {
          this.chatPendingId.set(null);
          this.chatStore.refreshConversations();
          void this.router.navigate(['/driver/chat'], { queryParams: { room: room.roomId } });
        },
        error: (error: unknown) => {
          this.chatPendingId.set(null);
          if (isUnauthorized(error)) return;
          this.toast.error(problemDetailMessage(error, 'Could not open chat. Please try again.'));
        },
      });
  }

  protected async markComplete(id: number): Promise<void> {
    if (this.completingId() !== null || this.confirming) return;
    const card = this.cards().find((item) => item.id === id);
    if (!card || card.isCompleted) return;

    this.confirming = true;
    let confirmed = false;
    try {
      const result = await Swal.fire({
        title: 'Mark delivery complete?',
        text: `Confirm that delivery ${card.code} has been completed.`,
        icon: 'question',
        showCancelButton: true,
        confirmButtonText: 'Mark complete',
        cancelButtonText: 'Cancel',
      });
      confirmed = result.isConfirmed;
    } finally {
      this.confirming = false;
    }
    if (!confirmed || this.destroyed) return;
    if (this.completingId() !== null) return;
    const current = this.orders().find((order) => order.id === id);
    if (!current || current.deliveryStatus === 'completed') return;

    this.completingId.set(id);
    this.driverService
      .completeOrder(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.completingId.set(null);
          this.orders.update((orders) =>
            this.sortOrders(orders.map((order) => (order.id === updated.id ? updated : order))),
          );
          this.toast.success('Delivery marked complete.');
        },
        error: (error: unknown) => {
          this.completingId.set(null);
          if (isUnauthorized(error)) return;
          this.toast.error(
            problemDetailMessage(error, 'Could not complete delivery. Please try again.'),
          );
        },
      });
  }

  private sortOrders(orders: readonly DriverOrderResponse[]): DriverOrderResponse[] {
    return [...orders].sort((first, second) => {
      const firstGroup = first.deliveryStatus === 'completed' ? 1 : 0;
      const secondGroup = second.deliveryStatus === 'completed' ? 1 : 0;
      if (firstGroup !== secondGroup) return firstGroup - secondGroup;
      const firstCreated = first.createdAt ?? '';
      const secondCreated = second.createdAt ?? '';
      if (firstCreated !== secondCreated) return firstCreated < secondCreated ? 1 : -1;
      return second.id - first.id;
    });
  }
}
