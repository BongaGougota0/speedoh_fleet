import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { Subject, debounceTime, distinctUntilChanged, map } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { OrdersService } from '../../core/orders/orders.service';
import { OrderResponse } from '../../core/orders/orders.models';
import { formatDateTime, formatOrderStatus, formatZar } from '../../shared/format/format.util';
import { isUnauthorized, problemDetailMessage } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

interface OrderRow {
  id: number;
  code: string;
  customerName: string;
  statusLabel: string;
  totalLabel: string;
  methodLabel: string;
  createdLabel: string;
}

@Component({
  selector: 'app-orders',
  imports: [DashboardShell],
  templateUrl: './orders.html',
  styleUrl: './orders.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Orders implements OnInit {
  private readonly ordersService = inject(OrdersService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly searchTerms = new Subject<string>();

  protected readonly pageSizes = [10, 25, 50];
  protected readonly orders = signal<OrderResponse[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(10);
  protected readonly search = signal('');
  protected readonly totalElements = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly rows = computed<OrderRow[]>(() =>
    this.orders().map((order) => ({
      id: order.id,
      code: order.code,
      customerName: order.customerName,
      statusLabel: formatOrderStatus(order.status),
      totalLabel: formatZar(order.total),
      methodLabel: order.paymentMethodName ?? '—',
      createdLabel: formatDateTime(order.createdAt),
    })),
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
          this.toast.error(
            problemDetailMessage(error, 'Could not load orders. Please try again.'),
          );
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
}
