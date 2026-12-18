import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { PortalShell } from '../../../shared/portal-shell/portal-shell';
import { ClientOrdersService } from '../../../core/client/client-orders.service';
import {
  CreateClientOrderRequest,
  DeliveryZoneResponse,
  PackageTypeResponse,
} from '../../../core/client/client-orders.models';
import { isUnauthorized, problemDetailMessage } from '../../../core/http/problem-detail';
import { ToastService } from '../../../core/toast/toast.service';

const ALLOWED_IMAGE_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp']);
const MAX_IMAGES = 5;
const MAX_IMAGE_SIZE_BYTES = 5 * 1024 * 1024;
const MAX_TEXT_LENGTH = 191;
const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
const TIME_PATTERN = /^([01]\d|2[0-3]):[0-5]\d$/;

interface SelectedImage {
  file: File;
  url: string;
}

function todayIso(): string {
  const now = new Date();
  const year = now.getFullYear();
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

function optionalPattern(pattern: RegExp): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (value === null || value === undefined || value === '') return null;
    if (typeof value !== 'string' || !pattern.test(value)) return { pattern: true };
    return null;
  };
}

function trimmedRequiredValidator(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  if (typeof value !== 'string' || value.trim().length === 0) return { required: true };
  return null;
}

function positiveDecimalValidator(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  if (value === null || value === undefined) return null;
  if (typeof value === 'string' && value.trim() === '') return null;
  const numericValue = typeof value === 'number' ? value : Number(value);
  if (!Number.isFinite(numericValue) || numericValue <= 0) return { positive: true };
  const text = typeof value === 'string' ? value.trim() : String(numericValue);
  if (!/^\d{1,8}(\.\d{1,2})?$/.test(text)) return { decimalDigits: true };
  return null;
}

function deliveryScheduleValidator(group: AbstractControl): ValidationErrors | null {
  const pickupDate = String(group.get('pickupDate')?.value ?? '');
  const pickupTime = String(group.get('pickupTime')?.value ?? '').slice(0, 5);
  const deliveryDate = String(group.get('deliveryDate')?.value ?? '');
  const deliveryTime = String(group.get('deliveryTime')?.value ?? '').slice(0, 5);
  const errors: ValidationErrors = {};
  if (deliveryTime && !deliveryDate) {
    errors['deliveryTimeRequiresDate'] = true;
  }
  if (deliveryDate && pickupDate && deliveryDate < pickupDate) {
    errors['deliveryDateBeforePickup'] = true;
  }
  if (
    deliveryDate &&
    deliveryTime &&
    pickupDate &&
    pickupTime &&
    deliveryDate === pickupDate &&
    deliveryTime < pickupTime
  ) {
    errors['deliveryTimeBeforePickup'] = true;
  }
  return Object.keys(errors).length > 0 ? errors : null;
}

function optionalNumber(value: unknown): number | null {
  if (value === null || value === undefined) return null;
  if (typeof value === 'string' && value.trim().length === 0) return null;
  const numeric = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(numeric) ? numeric : null;
}

function optionalText(value: string | null | undefined): string | null {
  const trimmed = typeof value === 'string' ? value.trim() : '';
  return trimmed.length > 0 ? trimmed : null;
}

function requiredText(value: string | null | undefined): string {
  return (value ?? '').trim();
}

function normalizeTime(value: string | null | undefined): string {
  return (value ?? '').trim().slice(0, 5);
}

@Component({
  selector: 'app-client-new-order',
  imports: [PortalShell, ReactiveFormsModule, RouterLink],
  templateUrl: './client-new-order.html',
  styleUrl: './client-new-order.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ClientNewOrder implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly clientOrdersService = inject(ClientOrdersService);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly today = todayIso();
  protected readonly packageTypes = signal<PackageTypeResponse[]>([]);
  protected readonly packageTypesLoading = signal(true);
  protected readonly packageTypesError = signal(false);
  protected readonly zones = signal<DeliveryZoneResponse[]>([]);
  protected readonly zonesLoading = signal(true);
  protected readonly zonesError = signal(false);
  protected readonly images = signal<SelectedImage[]>([]);
  protected readonly saving = signal(false);

  protected readonly packageTypePlaceholder = computed(() => {
    if (this.packageTypesLoading()) return 'Loading package types…';
    if (this.packageTypesError()) return 'Could not load package types';
    return 'Select package type';
  });

  protected readonly zonePlaceholder = computed(() => {
    if (this.zonesLoading()) return 'Loading delivery zones…';
    if (this.zonesError()) return 'Could not load delivery zones';
    return 'Select delivery zone';
  });

  protected readonly form = this.fb.group(
    {
      packageTypeId: this.fb.control<string>('', { validators: [Validators.required] }),
      deliveryZoneId: this.fb.control<string>('', { validators: [Validators.required] }),
      weight: this.fb.control<string | number | null>(null, {
        validators: [Validators.required, positiveDecimalValidator],
      }),
      width: this.fb.control<string | number | null>(null, {
        validators: [positiveDecimalValidator],
      }),
      length: this.fb.control<string | number | null>(null, {
        validators: [positiveDecimalValidator],
      }),
      height: this.fb.control<string | number | null>(null, {
        validators: [positiveDecimalValidator],
      }),
      pickupDate: this.fb.control<string>('', {
        validators: [Validators.required, Validators.pattern(DATE_PATTERN)],
      }),
      pickupTime: this.fb.control<string>('', {
        validators: [Validators.required, Validators.pattern(TIME_PATTERN)],
      }),
      deliveryDate: this.fb.control<string>('', {
        validators: [optionalPattern(DATE_PATTERN)],
      }),
      deliveryTime: this.fb.control<string>('', {
        validators: [optionalPattern(TIME_PATTERN)],
      }),
      pickupContactName: this.fb.control<string>('', {
        validators: [trimmedRequiredValidator, Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      pickupPhone: this.fb.control<string>('', {
        validators: [trimmedRequiredValidator, Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      pickupAddress: this.fb.control<string>('', {
        validators: [trimmedRequiredValidator, Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      pickupNote: this.fb.control<string>('', {
        validators: [Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      deliveryContactName: this.fb.control<string>('', {
        validators: [trimmedRequiredValidator, Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      deliveryPhone: this.fb.control<string>('', {
        validators: [trimmedRequiredValidator, Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      deliveryAddress: this.fb.control<string>('', {
        validators: [trimmedRequiredValidator, Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      deliveryNote: this.fb.control<string>('', {
        validators: [Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
      note: this.fb.control<string>('', {
        validators: [Validators.maxLength(MAX_TEXT_LENGTH)],
      }),
    },
    { validators: [deliveryScheduleValidator] },
  );

  constructor() {
    this.destroyRef.onDestroy(() => {
      for (const image of this.images()) {
        URL.revokeObjectURL(image.url);
      }
    });
  }

  ngOnInit(): void {
    this.loadPackageTypes();
    this.loadZones();
  }

  protected loadPackageTypes(): void {
    this.packageTypesLoading.set(true);
    this.packageTypesError.set(false);
    this.clientOrdersService
      .getPackageTypes()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (types) => {
          this.packageTypes.set(types);
          this.packageTypesLoading.set(false);
        },
        error: () => {
          this.packageTypesLoading.set(false);
          this.packageTypesError.set(true);
        },
      });
  }

  protected loadZones(): void {
    this.zonesLoading.set(true);
    this.zonesError.set(false);
    this.clientOrdersService
      .getDeliveryZones()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (zones) => {
          this.zones.set(zones);
          this.zonesLoading.set(false);
        },
        error: () => {
          this.zonesLoading.set(false);
          this.zonesError.set(true);
        },
      });
  }

  protected onImagesSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const files = input.files ? Array.from(input.files) : [];
    input.value = '';
    if (files.length === 0) return;
    const validationError = this.validateImages(files);
    if (validationError) {
      this.toast.error(validationError);
      return;
    }
    const previews: SelectedImage[] = files.map((file) => ({
      file,
      url: URL.createObjectURL(file),
    }));
    this.images.update((current) => [...current, ...previews]);
  }

  protected removeImage(image: SelectedImage): void {
    if (this.saving()) return;
    URL.revokeObjectURL(image.url);
    this.images.update((current) => current.filter((item) => item !== image));
  }

  protected requiredTextError(control: AbstractControl, label: string): string | null {
    if (!control.touched || !control.invalid) return null;
    if (control.hasError('required')) return `${label} is required.`;
    if (control.hasError('maxlength')) return `${label} must be 191 characters or fewer.`;
    return null;
  }

  protected maxLengthError(control: AbstractControl, label: string): string | null {
    if (!control.touched || !control.hasError('maxlength')) return null;
    return `${label} must be 191 characters or fewer.`;
  }

  protected numericError(control: AbstractControl, label: string, required = false): string | null {
    if (!control.touched || !control.invalid) return null;
    if (required && control.hasError('required')) return `${label} is required.`;
    if (control.hasError('positive')) return `${label} must be greater than 0.`;
    if (control.hasError('decimalDigits')) {
      return `${label} can have up to 8 digits and 2 decimal places.`;
    }
    return null;
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    if (this.saving()) return;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const request = this.buildRequest();
    const files = this.images().map((image) => image.file);
    this.saving.set(true);
    this.clientOrdersService
      .createOrder(request, files)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.toast.success('Order created.');
          void this.router.navigate(['/client/orders']);
        },
        error: (error: unknown) => {
          this.saving.set(false);
          if (isUnauthorized(error)) return;
          this.toast.error(
            problemDetailMessage(error, 'Could not create order. Please try again.'),
          );
        },
      });
  }

  private validateImages(files: readonly File[]): string | null {
    if (this.images().length + files.length > MAX_IMAGES) {
      return 'You can attach at most 5 images.';
    }
    for (const file of files) {
      if (file.size === 0) return 'Image files cannot be empty.';
      if (!ALLOWED_IMAGE_TYPES.has(file.type.trim().toLowerCase())) {
        return 'Only JPEG, PNG or WebP images are allowed.';
      }
      if (file.size > MAX_IMAGE_SIZE_BYTES) {
        return 'Each image must be 5 MB or smaller.';
      }
    }
    return null;
  }

  private buildRequest(): CreateClientOrderRequest {
    const raw = this.form.getRawValue();
    const deliveryTime = raw.deliveryTime?.trim() ?? '';
    return {
      packageTypeId: Number(raw.packageTypeId),
      deliveryZoneId: Number(raw.deliveryZoneId),
      weight: Number(raw.weight),
      width: optionalNumber(raw.width),
      length: optionalNumber(raw.length),
      height: optionalNumber(raw.height),
      pickupDate: requiredText(raw.pickupDate),
      pickupTime: normalizeTime(raw.pickupTime),
      deliveryDate: optionalText(raw.deliveryDate),
      deliveryTime: deliveryTime.length > 0 ? normalizeTime(deliveryTime) : null,
      pickupContactName: requiredText(raw.pickupContactName),
      pickupPhone: requiredText(raw.pickupPhone),
      pickupAddress: requiredText(raw.pickupAddress),
      pickupNote: optionalText(raw.pickupNote),
      deliveryContactName: requiredText(raw.deliveryContactName),
      deliveryPhone: requiredText(raw.deliveryPhone),
      deliveryAddress: requiredText(raw.deliveryAddress),
      deliveryNote: optionalText(raw.deliveryNote),
      note: optionalText(raw.note),
    };
  }
}
