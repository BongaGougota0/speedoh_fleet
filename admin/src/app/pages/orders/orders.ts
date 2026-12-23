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
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import {
  Observable,
  Subject,
  catchError,
  debounceTime,
  distinctUntilChanged,
  forkJoin,
  map,
  of,
  takeUntil,
} from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import Swal from 'sweetalert2';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { ImageSlider } from '../../shared/image-slider/image-slider';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { OrdersService } from '../../core/orders/orders.service';
import { FleetService } from '../../core/fleet/fleet.service';
import { Driver } from '../../core/fleet/fleet.models';
import {
  CancelOrderRequest,
  EditableOrderStatus,
  OrderDetailResponse,
  OrderResponse,
  StopDetailResponse,
  UpdateOrderRequest,
} from '../../core/orders/orders.models';
import {
  formatDateTime,
  formatDeliveryStatus,
  formatOrderStatus,
  formatSchedule,
  formatZar,
} from '../../shared/format/format.util';
import { isUnauthorized, problemDetailMessage } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';
import { ChatApiService } from '../../core/chat/chat-api.service';
import { PresenceStore } from '../../core/presence/presence.store';

interface OrderRow {
  id: number;
  code: string;
  customerName: string;
  status: string;
  statusLabel: string;
  totalLabel: string;
  methodLabel: string;
  createdLabel: string;
  driverId: number | null;
  driverName: string | null;
  chatEnabled: boolean;
  chatTitle: string;
  driverOnline: boolean;
}

interface StopView {
  contact: string;
  phone: string;
  address: string;
  note: string;
}

interface DetailView {
  code: string;
  status: string;
  deliveryStatus: string;
  customerName: string;
  customerEmail: string;
  customerPhone: string;
  driver: string;
  packageType: string;
  paymentMethod: string;
  subTotal: string;
  discount: string;
  deliveryFee: string;
  commission: string;
  total: string;
  pickup: string;
  delivery: string;
  weight: string;
  width: string;
  length: string;
  height: string;
  payer: string;
  note: string;
  reason: string;
  createdAt: string;
  updatedAt: string;
  completedAt: string;
  pickupStop: StopView;
  deliveryStop: StopView;
}

interface DetailField {
  key: string;
  label: string;
  value: string;
  wide: boolean;
}

interface DetailResult {
  detail: OrderDetailResponse | null;
  error: unknown;
}

interface DriversResult {
  drivers: Driver[];
  error: unknown;
}

interface StatusOption {
  value: EditableOrderStatus;
  label: string;
}

function formatRawNumber(value: number | null): string {
  return value === null ? '—' : String(value);
}

function orDash(value: string | null): string {
  return value || '—';
}

function stopView(stop: StopDetailResponse | null): StopView {
  return {
    contact: orDash(stop?.name ?? null),
    phone: orDash(stop?.phone ?? null),
    address: orDash(stop?.address ?? null),
    note: orDash(stop?.note ?? null),
  };
}

@Component({
  selector: 'app-orders',
  imports: [DashboardShell, ReactiveFormsModule, ImageSlider, Skeleton],
  templateUrl: './orders.html',
  styleUrl: './orders.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Orders implements OnInit {
  private readonly ordersService = inject(OrdersService);
  private readonly fleetService = inject(FleetService);
  private readonly chatApi = inject(ChatApiService);
  private readonly presenceStore = inject(PresenceStore);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly orderModal = viewChild<ElementRef<HTMLDialogElement>>('orderModal');
  private readonly searchTerms = new Subject<string>();
  private readonly modalClose$ = new Subject<void>();
  private modalSession = 0;

  protected readonly pageSizes = [10, 25, 50];
  protected readonly orders = signal<OrderResponse[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(10);
  protected readonly search = signal('');
  protected readonly totalElements = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly selectedOrderId = signal<number | null>(null);
  protected readonly detail = signal<OrderDetailResponse | null>(null);
  protected readonly detailLoading = signal(false);
  protected readonly detailError = signal(false);
  protected readonly modalMode = signal<'view' | 'edit'>('view');
  protected readonly detailDrivers = signal<Driver[]>([]);
  protected readonly driversFailed = signal(false);
  protected readonly updating = signal(false);
  protected readonly cancelling = signal(false);
  protected readonly chatPendingId = signal<number | null>(null);
  protected readonly skeletonFields = [0, 1, 2, 3, 4, 5, 6, 7];

  protected readonly editableStatuses: ReadonlyArray<StatusOption> = [
    { value: 'pending', label: formatOrderStatus('pending') },
    { value: 'request', label: formatOrderStatus('request') },
    { value: 'review', label: formatOrderStatus('review') },
    { value: 'failed', label: formatOrderStatus('failed') },
    { value: 'successful', label: formatOrderStatus('successful') },
  ];

  protected readonly editForm = this.fb.nonNullable.group({
    driverId: [''],
    status: [
      '',
      [Validators.required, Validators.pattern('pending|request|review|failed|successful')],
    ],
    note: ['', Validators.maxLength(191)],
  });

  protected readonly rows = computed<OrderRow[]>(() =>
    this.orders().map((order) => {
      const chatEnabled = order.driverId !== null && order.status !== 'cancelled';
      return {
        id: order.id,
        code: order.code,
        customerName: order.customerName,
        status: order.status,
        statusLabel: formatOrderStatus(order.status),
        totalLabel: formatZar(order.total),
        methodLabel: order.paymentMethodName ?? '—',
        createdLabel: formatDateTime(order.createdAt),
        driverId: order.driverId,
        driverName: order.driverName,
        chatEnabled,
        chatTitle:
          order.status === 'cancelled'
            ? 'Chat unavailable for cancelled orders'
            : order.driverId === null
              ? 'Assign a driver to start a chat'
              : 'Message driver',
        driverOnline: this.presenceStore.isOnline(order.driverId),
      };
    }),
  );

  protected readonly skeletonRows = computed(() =>
    Array.from({ length: this.size() }, (_, index) => index),
  );

  protected readonly modalBusy = computed(
    () => this.detailLoading() || this.updating() || this.cancelling(),
  );

  protected readonly modalLocked = computed(() => this.updating() || this.cancelling());

  protected readonly busyText = computed(() => {
    if (this.updating()) return 'Updating order…';
    if (this.cancelling()) return 'Cancelling order…';
    return 'Loading order…';
  });

  protected readonly detailView = computed<DetailView | null>(() => {
    const order = this.detail();
    if (!order) return null;
    return {
      code: order.code,
      status: formatOrderStatus(order.status),
      deliveryStatus: formatDeliveryStatus(order.deliveryStatus),
      customerName: orDash(order.customerName),
      customerEmail: orDash(order.customerEmail),
      customerPhone: orDash(order.customerPhone),
      driver: order.driverName || 'Unassigned',
      packageType: orDash(order.packageTypeName),
      paymentMethod: orDash(order.paymentMethodName),
      subTotal: formatZar(order.subTotal),
      discount: formatZar(order.discount),
      deliveryFee: formatZar(order.deliveryFee),
      commission: formatZar(order.commission),
      total: formatZar(order.total),
      pickup: formatSchedule(order.pickupDate, order.pickupTime),
      delivery: formatSchedule(order.deliveryDate, order.deliveryTime),
      weight: formatRawNumber(order.weight),
      width: formatRawNumber(order.width),
      length: formatRawNumber(order.length),
      height: formatRawNumber(order.height),
      payer: order.payer ? 'Yes' : 'No',
      note: orDash(order.note),
      reason: orDash(order.reason),
      createdAt: formatDateTime(order.createdAt),
      updatedAt: formatDateTime(order.updatedAt),
      completedAt: formatDateTime(order.completedAt),
      pickupStop: stopView(order.pickupStop),
      deliveryStop: stopView(order.deliveryStop),
    };
  });

  protected readonly detailFields = computed<DetailField[]>(() => {
    const view = this.detailView();
    if (!view) return [];
    return [
      { key: 'code', label: 'Code', value: view.code, wide: false },
      { key: 'status', label: 'Status', value: view.status, wide: false },
      { key: 'deliveryStatus', label: 'Delivery status', value: view.deliveryStatus, wide: false },
      { key: 'customerName', label: 'Customer name', value: view.customerName, wide: false },
      { key: 'customerEmail', label: 'Email', value: view.customerEmail, wide: false },
      { key: 'customerPhone', label: 'Phone', value: view.customerPhone, wide: false },
      { key: 'driver', label: 'Driver', value: view.driver, wide: false },
      { key: 'packageType', label: 'Package type', value: view.packageType, wide: false },
      { key: 'paymentMethod', label: 'Payment method', value: view.paymentMethod, wide: false },
      { key: 'subTotal', label: 'Subtotal', value: view.subTotal, wide: false },
      { key: 'discount', label: 'Discount', value: view.discount, wide: false },
      { key: 'deliveryFee', label: 'Delivery fee', value: view.deliveryFee, wide: false },
      { key: 'commission', label: 'Commission', value: view.commission, wide: false },
      { key: 'total', label: 'Total', value: view.total, wide: false },
      { key: 'pickup', label: 'Pickup', value: view.pickup, wide: false },
      { key: 'delivery', label: 'Delivery', value: view.delivery, wide: false },
      { key: 'weight', label: 'Weight', value: view.weight, wide: false },
      { key: 'width', label: 'Width', value: view.width, wide: false },
      { key: 'length', label: 'Length', value: view.length, wide: false },
      { key: 'height', label: 'Height', value: view.height, wide: false },
      { key: 'payer', label: 'Payer', value: view.payer, wide: false },
      { key: 'note', label: 'Note', value: view.note, wide: true },
      { key: 'reason', label: 'Reason', value: view.reason, wide: true },
      {
        key: 'pickupStopContact',
        label: 'Pickup stop contact',
        value: view.pickupStop.contact,
        wide: false,
      },
      {
        key: 'pickupStopPhone',
        label: 'Pickup stop phone',
        value: view.pickupStop.phone,
        wide: false,
      },
      {
        key: 'pickupStopAddress',
        label: 'Pickup stop address',
        value: view.pickupStop.address,
        wide: true,
      },
      {
        key: 'pickupStopNote',
        label: 'Pickup stop note',
        value: view.pickupStop.note,
        wide: true,
      },
      {
        key: 'deliveryStopContact',
        label: 'Delivery stop contact',
        value: view.deliveryStop.contact,
        wide: false,
      },
      {
        key: 'deliveryStopPhone',
        label: 'Delivery stop phone',
        value: view.deliveryStop.phone,
        wide: false,
      },
      {
        key: 'deliveryStopAddress',
        label: 'Delivery stop address',
        value: view.deliveryStop.address,
        wide: true,
      },
      {
        key: 'deliveryStopNote',
        label: 'Delivery stop note',
        value: view.deliveryStop.note,
        wide: true,
      },
      { key: 'createdAt', label: 'Created at', value: view.createdAt, wide: false },
      { key: 'updatedAt', label: 'Updated at', value: view.updatedAt, wide: false },
      { key: 'completedAt', label: 'Completed at', value: view.completedAt, wide: false },
    ];
  });

  protected readonly editReadOnlyFields = computed(() =>
    this.detailFields().filter((field) => !['driver', 'status', 'note'].includes(field.key)),
  );

  constructor() {
    this.searchTerms
      .pipe(
        debounceTime(300),
        map((value) => value.trim()),
        distinctUntilChanged(),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((search) => {
        this.search.set(search);
        this.page.set(0);
        this.loadOrders();
      });
  }

  ngOnInit(): void {
    this.loadOrders();
  }

  protected loadOrders(): void {
    this.loading.set(true);
    this.error.set(null);
    this.ordersService
      .getOrders({ search: this.search(), page: this.page(), size: this.size() })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (response) => {
          this.orders.set(response.content);
          this.totalElements.set(response.totalElements);
          this.totalPages.set(response.totalPages);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.loading.set(false);
          if (isUnauthorized(error)) return;
          this.error.set('Could not load orders.');
          this.orders.set([]);
          this.totalElements.set(0);
          this.totalPages.set(0);
          this.toast.error(problemDetailMessage(error, 'Could not load orders. Please try again.'));
        },
      });
  }

  protected onSearchInput(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.searchTerms.next(value);
  }

  protected onSizeChange(event: Event): void {
    const value = Number((event.target as HTMLSelectElement).value);
    if (!this.pageSizes.includes(value)) return;
    this.size.set(value);
    this.page.set(0);
    this.loadOrders();
  }

  protected prevPage(): void {
    if (this.page() <= 0) return;
    this.page.update((page) => page - 1);
    this.loadOrders();
  }

  protected nextPage(): void {
    if (this.page() >= this.totalPages() - 1) return;
    this.page.update((page) => page + 1);
    this.loadOrders();
  }

  protected openChat(order: OrderRow): void {
    if (!order.chatEnabled || this.chatPendingId() !== null) return;
    this.chatPendingId.set(order.id);
    this.chatApi
      .createRoom(order.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (room) => {
          this.chatPendingId.set(null);
          this.presenceStore.refreshConversations();
          void this.router.navigate(['/chat'], { queryParams: { room: room.roomId } });
        },
        error: (error: unknown) => {
          this.chatPendingId.set(null);
          if (isUnauthorized(error)) return;
          this.toast.error(problemDetailMessage(error, 'Could not open chat. Please try again.'));
        },
      });
  }

  protected openOrder(id: number, mode: 'view' | 'edit'): void {
    const row = this.orders().find((order) => order.id === id);
    const effectiveMode = mode === 'edit' && row?.status === 'cancelled' ? 'view' : mode;
    this.resetModalState();
    this.selectedOrderId.set(id);
    this.modalMode.set(effectiveMode);
    this.openOrderDialog();
    this.loadModal(id, true);
  }

  protected retryOrderLoad(): void {
    const id = this.selectedOrderId();
    if (id === null) return;
    this.loadModal(id, this.driversFailed());
  }

  protected enterEditMode(): void {
    const order = this.detail();
    if (!order || order.status === 'cancelled' || this.modalLocked()) return;
    this.populateEditForm(order);
    this.modalMode.set('edit');
  }

  protected cancelEdit(): void {
    if (this.modalLocked()) return;
    const order = this.detail();
    if (order) {
      this.populateEditForm(order);
    }
    this.modalMode.set('view');
  }

  protected onSaveOrder(event: Event): void {
    event.preventDefault();
    if (this.modalMode() !== 'edit' || this.modalLocked()) return;
    const order = this.detail();
    const id = this.selectedOrderId();
    if (!order || id === null || order.status === 'cancelled') return;
    if (this.editForm.invalid) {
      this.editForm.markAllAsTouched();
      return;
    }

    const raw = this.editForm.getRawValue();
    const note = raw.note.trim();
    const payload: UpdateOrderRequest = {
      driverId: raw.driverId === '' ? null : Number(raw.driverId),
      status: raw.status as EditableOrderStatus,
      note: note.length > 0 ? note : null,
    };

    this.updating.set(true);
    this.ordersService
      .updateOrder(id, payload)
      .pipe(takeUntil(this.modalClose$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.updating.set(false);
          this.detail.set(updated);
          this.modalMode.set('view');
          this.detailError.set(false);
          this.populateEditForm(updated);
          this.toast.success('Order updated.');
          this.loadOrders();
        },
        error: (error: unknown) => {
          this.updating.set(false);
          if (isUnauthorized(error)) return;
          this.toast.error(
            problemDetailMessage(error, 'Could not update order. Please try again.'),
          );
        },
      });
  }

  protected async onCancelOrder(): Promise<void> {
    const order = this.detail();
    const id = this.selectedOrderId();
    if (!order || id === null || order.status === 'cancelled' || this.modalLocked()) return;
    const session = this.modalSession;

    const result = await Swal.fire({
      title: 'Cancel order?',
      text: 'This will mark the order as cancelled. It will remain in the list.',
      input: 'textarea',
      inputPlaceholder: 'Reason (optional)',
      inputAttributes: { maxlength: '191', 'aria-label': 'Cancellation reason' },
      inputValidator: (value) => {
        if (value && value.length > 191) {
          return 'Reason must be 191 characters or fewer.';
        }
        return undefined;
      },
      showCancelButton: true,
      confirmButtonText: 'Cancel order',
      cancelButtonText: 'Keep order',
    });
    if (!result.isConfirmed) return;
    if (
      session !== this.modalSession ||
      this.selectedOrderId() !== id ||
      this.detail()?.id !== id ||
      this.detail()?.status === 'cancelled' ||
      this.modalLocked()
    ) {
      return;
    }

    const rawReason = typeof result.value === 'string' ? result.value : '';
    const reason = rawReason.trim();
    const payload: CancelOrderRequest = { reason: reason.length > 0 ? reason : null };

    this.cancelling.set(true);
    this.ordersService
      .cancelOrder(id, payload)
      .pipe(takeUntil(this.modalClose$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.cancelling.set(false);
          this.detail.set(updated);
          this.modalMode.set('view');
          this.detailError.set(false);
          this.populateEditForm(updated);
          this.toast.success('Order cancelled.');
          this.loadOrders();
        },
        error: (error: unknown) => {
          this.cancelling.set(false);
          if (isUnauthorized(error)) return;
          this.toast.error(
            problemDetailMessage(error, 'Could not cancel order. Please try again.'),
          );
        },
      });
  }

  protected onOrderDialogCancel(event: Event): void {
    if (this.modalLocked()) {
      event.preventDefault();
    }
  }

  protected onOrderDialogClose(): void {
    this.resetModalState();
  }

  protected onOrderCloseRequest(): void {
    if (this.modalLocked()) return;
    this.closeOrderDialog();
    this.resetModalState();
  }

  private loadModal(id: number, loadDrivers: boolean): void {
    this.detailLoading.set(true);
    this.detailError.set(false);
    const detailRequest = this.ordersService.getOrder(id).pipe(
      map((detail): DetailResult => ({ detail, error: null })),
      catchError((error: unknown) => of<DetailResult>({ detail: null, error })),
    );
    const driversRequest: Observable<DriversResult | null> = loadDrivers
      ? this.fleetService.getDrivers().pipe(
          map((drivers): DriversResult => ({ drivers, error: null })),
          catchError((error: unknown) => of<DriversResult>({ drivers: [], error })),
        )
      : of(null);
    forkJoin({ detail: detailRequest, drivers: driversRequest })
      .pipe(takeUntil(this.modalClose$), takeUntilDestroyed(this.destroyRef))
      .subscribe(({ detail: detailResult, drivers: driversResult }) => {
        if (driversResult) {
          this.applyDriversResult(driversResult);
        }
        if (detailResult.error) {
          this.detailLoading.set(false);
          if (isUnauthorized(detailResult.error)) return;
          this.detailError.set(true);
          this.toast.error(
            problemDetailMessage(detailResult.error, 'Could not load order. Please try again.'),
          );
          return;
        }
        this.detailLoading.set(false);
        if (detailResult.detail) {
          this.applyLoadedOrder(detailResult.detail);
        }
      });
  }

  private applyDriversResult(result: DriversResult): void {
    if (result.error) {
      this.driversFailed.set(true);
      this.detailDrivers.set([]);
      this.syncEditControlState();
      if (!isUnauthorized(result.error)) {
        this.toast.error('Could not load drivers.');
      }
      return;
    }
    this.driversFailed.set(false);
    this.detailDrivers.set(result.drivers);
    this.syncEditControlState();
  }

  private applyLoadedOrder(order: OrderDetailResponse): void {
    this.detail.set(order);
    if (order.status === 'cancelled') {
      this.modalMode.set('view');
    } else {
      this.populateEditForm(order);
    }
    this.detailLoading.set(false);
  }

  private populateEditForm(order: OrderDetailResponse): void {
    this.editForm.reset(
      {
        driverId: order.driverId !== null ? String(order.driverId) : '',
        status: order.status === 'cancelled' ? '' : order.status,
        note: order.note ?? '',
      },
      { emitEvent: false },
    );
    this.editForm.markAsUntouched();
    this.syncEditControlState();
  }

  private syncEditControlState(): void {
    const driverControl = this.editForm.controls.driverId;
    if (this.driversFailed() && driverControl.enabled) {
      driverControl.disable({ emitEvent: false });
    } else if (!this.driversFailed() && driverControl.disabled) {
      driverControl.enable({ emitEvent: false });
    }
  }

  private resetModalState(): void {
    this.modalSession += 1;
    this.modalClose$.next();
    this.selectedOrderId.set(null);
    this.detail.set(null);
    this.detailLoading.set(false);
    this.detailError.set(false);
    this.modalMode.set('view');
    this.detailDrivers.set([]);
    this.driversFailed.set(false);
    this.updating.set(false);
    this.cancelling.set(false);
    this.editForm.reset({ driverId: '', status: '', note: '' }, { emitEvent: false });
    this.editForm.markAsUntouched();
    this.syncEditControlState();
  }

  private openOrderDialog(): void {
    const dialog = this.orderModal()?.nativeElement;
    if (dialog && typeof dialog.showModal === 'function') {
      dialog.showModal();
    }
  }

  private closeOrderDialog(): void {
    const dialog = this.orderModal()?.nativeElement;
    if (dialog && typeof dialog.close === 'function') {
      dialog.close();
    }
  }
}
