import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnInit,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subject, takeUntil } from 'rxjs';
import { PortalShell } from '../../../shared/portal-shell/portal-shell';
import { ImageSlider } from '../../../shared/image-slider/image-slider';
import { Skeleton } from '../../../shared/skeleton/skeleton';
import { ClientOrdersService } from '../../../core/client/client-orders.service';
import {
  ClientOrderDetailResponse,
  ClientOrderResponse,
} from '../../../core/client/client-orders.models';
import { DeliveryStatus, StopDetailResponse } from '../../../core/models/order-shared.models';
import {
  formatDateTime,
  formatDeliveryStatus,
  formatOrderStatus,
  formatSchedule,
  formatZar,
} from '../../../shared/format/format.util';
import { isUnauthorized, problemDetailMessage } from '../../../core/http/problem-detail';
import { ToastService } from '../../../core/toast/toast.service';

interface ClientOrderRow {
  id: number;
  code: string;
  packageType: string;
  pickup: string;
  delivery: string;
  paymentStatus: string;
  deliveryStatus: string;
  deliveryBadgeClass: string;
  total: string;
  created: string;
}

interface StopView {
  contact: string;
  phone: string;
  address: string;
  note: string;
}

interface DetailField {
  key: string;
  label: string;
  value: string;
  wide: boolean;
}

function orDash(value: string | null | undefined): string {
  return value && value.trim().length > 0 ? value : '—';
}

function formatRawNumber(value: number | null | undefined): string {
  return value === null || value === undefined ? '—' : String(value);
}

function stopView(stop: StopDetailResponse | null): StopView {
  return {
    contact: orDash(stop?.name),
    phone: orDash(stop?.phone),
    address: orDash(stop?.address),
    note: orDash(stop?.note),
  };
}

function badgeClassForStatus(status: DeliveryStatus): string {
  return status === 'completed' ? 'badge badge-completed' : 'badge badge-pending';
}

@Component({
  selector: 'app-client-orders',
  imports: [PortalShell, RouterLink, ImageSlider, Skeleton],
  templateUrl: './client-orders.html',
  styleUrl: './client-orders.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ClientOrders implements OnInit {
  private readonly clientOrdersService = inject(ClientOrdersService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly detailModal = viewChild<ElementRef<HTMLDialogElement>>('detailModal');
  private readonly modalClose$ = new Subject<void>();

  protected readonly orders = signal<ClientOrderResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly skeletonRows = [0, 1, 2, 3, 4];
  protected readonly skeletonFields = [0, 1, 2, 3, 4, 5, 6, 7];

  protected readonly selectedOrderId = signal<number | null>(null);
  protected readonly detail = signal<ClientOrderDetailResponse | null>(null);
  protected readonly detailLoading = signal(false);
  protected readonly detailError = signal(false);

  protected readonly rows = computed<ClientOrderRow[]>(() =>
    this.orders().map((order) => ({
      id: order.id,
      code: order.code,
      packageType: orDash(order.packageTypeName),
      pickup: formatSchedule(order.pickupDate, order.pickupTime),
      delivery: formatSchedule(order.deliveryDate, order.deliveryTime),
      paymentStatus: formatOrderStatus(order.status),
      deliveryStatus: formatDeliveryStatus(order.deliveryStatus),
      deliveryBadgeClass: badgeClassForStatus(order.deliveryStatus),
      total: formatZar(order.total),
      created: formatDateTime(order.createdAt),
    })),
  );

  protected readonly detailFields = computed<DetailField[]>(() => {
    const order = this.detail();
    if (!order) return [];
    const pickup = stopView(order.pickupStop);
    const delivery = stopView(order.deliveryStop);
    return [
      { key: 'code', label: 'Code', value: order.code, wide: false },
      {
        key: 'paymentStatus',
        label: 'Payment status',
        value: formatOrderStatus(order.status),
        wide: false,
      },
      {
        key: 'deliveryStatus',
        label: 'Delivery status',
        value: formatDeliveryStatus(order.deliveryStatus),
        wide: false,
      },
      { key: 'packageType', label: 'Package type', value: orDash(order.packageTypeName), wide: false },
      {
        key: 'paymentMethod',
        label: 'Payment method',
        value: orDash(order.paymentMethodName),
        wide: false,
      },
      { key: 'weight', label: 'Weight', value: formatRawNumber(order.weight), wide: false },
      { key: 'width', label: 'Width', value: formatRawNumber(order.width), wide: false },
      { key: 'length', label: 'Length', value: formatRawNumber(order.length), wide: false },
      { key: 'height', label: 'Height', value: formatRawNumber(order.height), wide: false },
      { key: 'payer', label: 'Payer', value: order.payer ? 'Yes' : 'No', wide: false },
      { key: 'subTotal', label: 'Subtotal', value: formatZar(order.subTotal), wide: false },
      { key: 'discount', label: 'Discount', value: formatZar(order.discount), wide: false },
      { key: 'deliveryFee', label: 'Delivery fee', value: formatZar(order.deliveryFee), wide: false },
      { key: 'total', label: 'Total', value: formatZar(order.total), wide: false },
      {
        key: 'pickup',
        label: 'Pickup',
        value: formatSchedule(order.pickupDate, order.pickupTime),
        wide: false,
      },
      {
        key: 'delivery',
        label: 'Delivery',
        value: formatSchedule(order.deliveryDate, order.deliveryTime),
        wide: false,
      },
      { key: 'note', label: 'Note', value: orDash(order.note), wide: true },
      { key: 'pickupContact', label: 'Pickup contact', value: pickup.contact, wide: false },
      { key: 'pickupPhone', label: 'Pickup phone', value: pickup.phone, wide: false },
      { key: 'pickupAddress', label: 'Pickup address', value: pickup.address, wide: true },
      { key: 'pickupNote', label: 'Pickup note', value: pickup.note, wide: true },
      {
        key: 'deliveryContact',
        label: 'Delivery contact',
        value: delivery.contact,
        wide: false,
      },
      { key: 'deliveryPhone', label: 'Delivery phone', value: delivery.phone, wide: false },
      {
        key: 'deliveryAddress',
        label: 'Delivery address',
        value: delivery.address,
        wide: true,
      },
      { key: 'deliveryNote', label: 'Delivery note', value: delivery.note, wide: true },
      {
        key: 'completedAt',
        label: 'Completed at',
        value: formatDateTime(order.completedAt),
        wide: false,
      },
      {
        key: 'createdAt',
        label: 'Created at',
        value: formatDateTime(order.createdAt),
        wide: false,
      },
      {
        key: 'updatedAt',
        label: 'Updated at',
        value: formatDateTime(order.updatedAt),
        wide: false,
      },
    ];
  });

  ngOnInit(): void {
    this.loadOrders();
  }

  protected loadOrders(): void {
    this.loading.set(true);
    this.error.set(null);
    this.clientOrdersService
      .getOrders()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (orders) => {
          this.orders.set(orders);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.loading.set(false);
          if (isUnauthorized(error)) return;
          this.error.set('Could not load orders.');
          this.orders.set([]);
          this.toast.error(problemDetailMessage(error, 'Could not load orders. Please try again.'));
        },
      });
  }

  protected openOrder(id: number): void {
    this.resetDetail();
    this.selectedOrderId.set(id);
    this.openDetailDialog();
    this.loadDetail(id);
  }

  protected retryDetail(): void {
    const id = this.selectedOrderId();
    if (id === null) return;
    this.loadDetail(id);
  }

  protected onDialogCancel(event: Event): void {
    event.preventDefault();
    this.onCloseRequest();
  }

  protected onDialogClose(): void {
    this.resetDetail();
  }

  protected onCloseRequest(): void {
    this.closeDetailDialog();
    this.resetDetail();
  }

  private loadDetail(id: number): void {
    this.detailLoading.set(true);
    this.detailError.set(false);
    this.clientOrdersService
      .getOrder(id)
      .pipe(takeUntil(this.modalClose$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (order) => {
          this.detail.set(order);
          this.detailLoading.set(false);
        },
        error: (error: unknown) => {
          this.detailLoading.set(false);
          if (isUnauthorized(error)) return;
          this.detailError.set(true);
          this.toast.error(problemDetailMessage(error, 'Could not load order. Please try again.'));
        },
      });
  }

  private resetDetail(): void {
    this.modalClose$.next();
    this.selectedOrderId.set(null);
    this.detail.set(null);
    this.detailLoading.set(false);
    this.detailError.set(false);
  }

  private openDetailDialog(): void {
    const dialog = this.detailModal()?.nativeElement;
    if (dialog && typeof dialog.showModal === 'function') {
      dialog.showModal();
    }
  }

  private closeDetailDialog(): void {
    const dialog = this.detailModal()?.nativeElement;
    if (dialog && typeof dialog.close === 'function') {
      dialog.close();
    }
  }
}
