import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnDestroy,
  OnInit,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { catchError, forkJoin, of } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { ImageSlider } from '../../shared/image-slider/image-slider';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { FleetService } from '../../core/fleet/fleet.service';
import {
  CarMake,
  CreateVehicleRequest,
  Driver,
  PackageType,
  UpdateVehicleRequest,
  VehicleResponse,
} from '../../core/fleet/fleet.models';
import { isUnauthorized, problemDetailMessage } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

@Component({
  selector: 'app-fleet',
  imports: [DashboardShell, ReactiveFormsModule, ImageSlider, Skeleton],
  templateUrl: './fleet.html',
  styleUrl: './fleet.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Fleet implements OnInit, AfterViewInit, OnDestroy {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly fb = inject(FormBuilder);
  private readonly fleetService = inject(FleetService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly vehicleModal = viewChild<ElementRef<HTMLDialogElement>>('vehicleModal');
  private readonly vehicleDetailModal =
    viewChild<ElementRef<HTMLDialogElement>>('vehicleDetailModal');
  private teardown: (() => void) | null = null;
  private detailOpened = false;

  protected readonly vehicles = signal<VehicleResponse[]>([]);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly optionsLoading = signal(true);
  protected readonly skeletonRows = [0, 1, 2, 3, 4, 5, 6, 7];
  protected readonly carMakes = signal<CarMake[]>([]);
  protected readonly drivers = signal<Driver[]>([]);
  protected readonly packageTypes = signal<PackageType[]>([]);
  protected readonly submitting = signal(false);
  protected readonly selectedMakeId = signal('');

  protected readonly detailMode = signal<'view' | 'edit'>('view');
  protected readonly detailVehicle = signal<VehicleResponse | null>(null);
  protected readonly detailSaving = signal(false);
  protected readonly detailSelectedMakeId = signal('');

  protected readonly form = this.fb.nonNullable.group({
    regNo: ['', [Validators.required, Validators.maxLength(15)]],
    carMakeId: ['', Validators.required],
    carModelId: ['', Validators.required],
    driverId: ['', Validators.required],
    packageTypeId: [''],
    color: [''],
    isActive: [true],
    verified: [false],
  });

  protected readonly detailForm = this.fb.nonNullable.group({
    regNo: ['', [Validators.required, Validators.maxLength(15)]],
    carMakeId: ['', Validators.required],
    carModelId: ['', Validators.required],
    driverId: ['', Validators.required],
    packageTypeId: [''],
    color: [''],
    isActive: [true],
    verified: [false],
  });

  protected readonly selectedModels = computed(
    () => this.carMakes().find((make) => String(make.id) === this.selectedMakeId())?.models ?? [],
  );

  protected readonly detailSelectedModels = computed(
    () =>
      this.carMakes().find((make) => String(make.id) === this.detailSelectedMakeId())?.models ?? [],
  );

  protected readonly canEdit = computed(
    () =>
      !this.optionsLoading() &&
      this.carMakes().length > 0 &&
      this.drivers().length > 0 &&
      this.packageTypes().length > 0,
  );

  protected readonly detailBusy = computed(() => this.optionsLoading() || this.detailSaving());

  protected readonly detailFallback = computed<{
    make: { value: number; label: string } | null;
    model: { value: number; label: string } | null;
    driver: { value: number; label: string } | null;
    packageType: { value: number; label: string } | null;
  }>(() => {
    const vehicle = this.detailVehicle();
    const empty = { make: null, model: null, driver: null, packageType: null };
    if (!vehicle || this.detailMode() === 'edit') return empty;
    return {
      make: !this.carMakes().some((make) => make.id === vehicle.carMakeId)
        ? { value: vehicle.carMakeId, label: vehicle.carMakeName }
        : null,
      model: !this.detailSelectedModels().some((model) => model.id === vehicle.carModelId)
        ? { value: vehicle.carModelId, label: vehicle.carModelName }
        : null,
      driver: !this.drivers().some((driver) => driver.id === vehicle.driverId)
        ? { value: vehicle.driverId, label: vehicle.driverName || '—' }
        : null,
      packageType:
        vehicle.packageTypeId !== null &&
        !this.packageTypes().some((type) => type.id === vehicle.packageTypeId)
          ? { value: vehicle.packageTypeId, label: vehicle.packageTypeName || '—' }
          : null,
    };
  });

  constructor() {
    this.form.controls.carMakeId.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((makeId) => {
        this.selectedMakeId.set(makeId);
        this.form.controls.carModelId.setValue('', { emitEvent: false });
        this.syncSelectDisabledState();
      });
    this.detailForm.controls.carMakeId.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((makeId) => {
        this.detailSelectedMakeId.set(makeId);
        this.detailForm.controls.carModelId.setValue('', { emitEvent: false });
        this.syncDetailControlState();
      });
    this.syncSelectDisabledState();
    this.syncDetailControlState();
  }

  ngOnInit(): void {
    this.loadVehicles();
    this.loadOptions();
  }

  ngAfterViewInit(): void {
    if ('commandForElement' in HTMLButtonElement.prototype) {
      return;
    }
    const buttons = this.host.nativeElement.querySelectorAll<HTMLButtonElement>('[commandfor]');
    const cleanups: Array<() => void> = [];
    buttons.forEach((button) => {
      const onClick = (): void => {
        if (button.disabled) return;
        const id = button.getAttribute('commandfor');
        const dialog = id
          ? this.host.nativeElement.querySelector<HTMLDialogElement>(`#${id}`)
          : null;
        if (!dialog) return;
        if (button.getAttribute('command') === 'close') dialog.close();
        else dialog.showModal();
      };
      button.addEventListener('click', onClick);
      cleanups.push(() => button.removeEventListener('click', onClick));
    });
    this.teardown = () => cleanups.forEach((dispose) => dispose());
  }

  ngOnDestroy(): void {
    this.teardown?.();
  }

  protected loadVehicles(): void {
    this.loading.set(true);
    this.loadError.set(false);
    this.fleetService
      .getVehicles()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (vehicles) => {
          this.vehicles.set(vehicles);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.loading.set(false);
          if (isUnauthorized(error)) return;
          this.loadError.set(true);
          this.toast.error(
            problemDetailMessage(error, 'Could not load vehicles. Please try again.'),
          );
        },
      });
  }

  protected loadOptions(): void {
    this.optionsLoading.set(true);
    let failed = false;
    const markFailed = (error: unknown): void => {
      if (!isUnauthorized(error)) failed = true;
    };

    forkJoin({
      carMakes: this.fleetService.getCarMakes().pipe(
        catchError((error: unknown) => {
          markFailed(error);
          return of([] as CarMake[]);
        }),
      ),
      drivers: this.fleetService.getDrivers().pipe(
        catchError((error: unknown) => {
          markFailed(error);
          return of([] as Driver[]);
        }),
      ),
      packageTypes: this.fleetService.getPackageTypes().pipe(
        catchError((error: unknown) => {
          markFailed(error);
          return of([] as PackageType[]);
        }),
      ),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(({ carMakes, drivers, packageTypes }) => {
        this.optionsLoading.set(false);
        this.carMakes.set(carMakes);
        this.drivers.set(drivers);
        this.packageTypes.set(packageTypes);
        this.syncSelectDisabledState();
        const detailVehicle = this.detailVehicle();
        if (detailVehicle) {
          this.populateDetailForm(detailVehicle);
        }
        if (failed) {
          this.toast.error('Could not load form options.');
        }
      });
  }

  protected onOpenModal(): void {
    this.resetForm();
  }

  protected resetForm(): void {
    this.form.reset({
      regNo: '',
      carMakeId: '',
      carModelId: '',
      driverId: '',
      packageTypeId: '',
      color: '',
      isActive: true,
      verified: false,
    });
    this.selectedMakeId.set('');
    this.submitting.set(false);
    this.syncSelectDisabledState();
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    if (this.submitting()) return;
    const raw = this.form.getRawValue();
    const requiredMissing =
      raw.regNo.trim().length === 0 ||
      raw.carMakeId === '' ||
      raw.carModelId === '' ||
      raw.driverId === '';
    if (this.form.invalid || requiredMissing) {
      this.form.markAllAsTouched();
      return;
    }

    const payload: CreateVehicleRequest = {
      regNo: raw.regNo.trim(),
      color: raw.color.trim() || null,
      carModelId: Number(raw.carModelId),
      driverId: Number(raw.driverId),
      packageTypeId: raw.packageTypeId ? Number(raw.packageTypeId) : null,
      isActive: raw.isActive,
      verified: raw.verified,
    };

    this.submitting.set(true);
    this.fleetService
      .createVehicle(payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.closeModal();
          this.resetForm();
          this.toast.success('Vehicle added.');
          this.loadVehicles();
        },
        error: (error: unknown) => {
          this.submitting.set(false);
          if (isUnauthorized(error)) return;
          this.toast.error(problemDetailMessage(error, 'Could not add vehicle. Please try again.'));
        },
      });
  }

  protected onRowActivate(vehicle: VehicleResponse): void {
    this.openDetailDialog(vehicle);
  }

  protected onRowKeydown(event: KeyboardEvent, vehicle: VehicleResponse): void {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.openDetailDialog(vehicle);
    }
  }

  protected enterEditMode(): void {
    const vehicle = this.detailVehicle();
    if (!vehicle || !this.canEdit() || this.detailSaving()) return;
    this.detailMode.set('edit');
    this.populateDetailForm(vehicle);
    this.detailForm.markAsUntouched();
    this.syncDetailControlState();
  }

  protected cancelEdit(): void {
    if (this.detailSaving()) return;
    const vehicle = this.detailVehicle();
    if (vehicle) {
      this.populateDetailForm(vehicle);
    }
    this.detailMode.set('view');
    this.detailForm.markAsUntouched();
    this.syncDetailControlState();
  }

  protected onSaveVehicle(event: Event): void {
    event.preventDefault();
    if (this.detailSaving() || this.detailMode() !== 'edit') return;
    const vehicle = this.detailVehicle();
    if (!vehicle) return;
    const raw = this.detailForm.getRawValue();
    const requiredMissing =
      raw.regNo.trim().length === 0 ||
      raw.carMakeId === '' ||
      raw.carModelId === '' ||
      raw.driverId === '';
    if (this.detailForm.invalid || requiredMissing) {
      this.detailForm.markAllAsTouched();
      return;
    }

    const payload: UpdateVehicleRequest = {
      regNo: raw.regNo.trim(),
      color: raw.color.trim() || null,
      carModelId: Number(raw.carModelId),
      driverId: Number(raw.driverId),
      packageTypeId: raw.packageTypeId ? Number(raw.packageTypeId) : null,
      isActive: raw.isActive,
      verified: raw.verified,
    };

    this.detailSaving.set(true);
    this.fleetService
      .updateVehicle(vehicle.id, payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.vehicles.update((list) =>
            list.map((item) => (item.id === updated.id ? updated : item)),
          );
          this.detailSaving.set(false);
          this.closeDetailDialog();
          this.resetDetailState();
          this.toast.success('Vehicle updated.');
        },
        error: (error: unknown) => {
          this.detailSaving.set(false);
          this.syncDetailControlState();
          if (isUnauthorized(error)) return;
          this.toast.error(
            problemDetailMessage(error, 'Could not update vehicle. Please try again.'),
          );
        },
      });
  }

  protected onDetailDialogCancel(event: Event): void {
    if (this.detailSaving()) {
      event.preventDefault();
    }
  }

  protected onDetailDialogClose(): void {
    this.resetDetailState();
  }

  protected onDetailCloseRequest(): void {
    if (this.detailSaving()) return;
    this.resetDetailState();
  }

  private openDetailDialog(vehicle: VehicleResponse): void {
    const shouldReloadOptions =
      this.detailOpened &&
      !this.optionsLoading() &&
      (this.carMakes().length === 0 ||
        this.drivers().length === 0 ||
        this.packageTypes().length === 0);
    this.detailOpened = true;
    this.detailMode.set('view');
    this.detailSaving.set(false);
    this.detailVehicle.set(vehicle);
    this.populateDetailForm(vehicle);
    this.detailForm.markAsUntouched();
    const dialog = this.vehicleDetailModal()?.nativeElement;
    if (dialog && typeof dialog.showModal === 'function') {
      dialog.showModal();
    }
    if (shouldReloadOptions) {
      this.loadOptions();
    }
  }

  private resetDetailState(): void {
    this.detailSaving.set(false);
    this.detailVehicle.set(null);
    this.detailMode.set('view');
    this.detailSelectedMakeId.set('');
    this.detailForm.reset(
      {
        regNo: '',
        carMakeId: '',
        carModelId: '',
        driverId: '',
        packageTypeId: '',
        color: '',
        isActive: true,
        verified: false,
      },
      { emitEvent: false },
    );
    this.detailForm.markAsUntouched();
    this.syncDetailControlState();
  }

  private populateDetailForm(vehicle: VehicleResponse): void {
    this.detailSelectedMakeId.set(String(vehicle.carMakeId));
    this.detailForm.reset(
      {
        regNo: vehicle.regNo,
        carMakeId: String(vehicle.carMakeId),
        carModelId: String(vehicle.carModelId),
        driverId: String(vehicle.driverId),
        packageTypeId: vehicle.packageTypeId !== null ? String(vehicle.packageTypeId) : '',
        color: vehicle.color ?? '',
        isActive: vehicle.isActive,
        verified: vehicle.verified,
      },
      { emitEvent: false },
    );
    this.syncDetailControlState();
  }

  private closeModal(): void {
    const dialog = this.vehicleModal()?.nativeElement;
    if (dialog && typeof dialog.close === 'function') {
      dialog.close();
    }
  }

  private closeDetailDialog(): void {
    const dialog = this.vehicleDetailModal()?.nativeElement;
    if (dialog && typeof dialog.close === 'function') {
      dialog.close();
    }
  }

  private syncSelectDisabledState(): void {
    const makeId = this.selectedMakeId();
    const modelEnabled =
      makeId !== '' &&
      this.carMakes().some((make) => String(make.id) === makeId && make.models.length > 0);
    this.setControlDisabled(this.form.controls.carMakeId, this.carMakes().length === 0);
    this.setControlDisabled(this.form.controls.driverId, this.drivers().length === 0);
    this.setControlDisabled(this.form.controls.packageTypeId, this.packageTypes().length === 0);
    this.setControlDisabled(this.form.controls.carModelId, !modelEnabled);
  }

  private syncDetailControlState(): void {
    const viewing = this.detailMode() === 'view';
    const makeId = this.detailSelectedMakeId();
    const modelEnabled =
      makeId !== '' &&
      this.carMakes().some((make) => String(make.id) === makeId && make.models.length > 0);
    this.setControlDisabled(this.detailForm.controls.regNo, viewing);
    this.setControlDisabled(this.detailForm.controls.color, viewing);
    this.setControlDisabled(this.detailForm.controls.isActive, viewing);
    this.setControlDisabled(this.detailForm.controls.verified, viewing);
    this.setControlDisabled(
      this.detailForm.controls.carMakeId,
      viewing || this.carMakes().length === 0,
    );
    this.setControlDisabled(this.detailForm.controls.carModelId, viewing || !modelEnabled);
    this.setControlDisabled(
      this.detailForm.controls.driverId,
      viewing || this.drivers().length === 0,
    );
    this.setControlDisabled(
      this.detailForm.controls.packageTypeId,
      viewing || this.packageTypes().length === 0,
    );
  }

  private setControlDisabled(control: AbstractControl, disabled: boolean): void {
    if (disabled && control.enabled) {
      control.disable({ emitEvent: false });
    } else if (!disabled && control.disabled) {
      control.enable({ emitEvent: false });
    }
  }
}
