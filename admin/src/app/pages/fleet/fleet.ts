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
import { FleetService } from '../../core/fleet/fleet.service';
import {
  CarMake,
  CreateVehicleRequest,
  Driver,
  PackageType,
  VehicleResponse,
} from '../../core/fleet/fleet.models';
import { isUnauthorized, problemDetailMessage } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

@Component({
  selector: 'app-fleet',
  imports: [DashboardShell, ReactiveFormsModule],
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
  private teardown: (() => void) | null = null;

  protected readonly vehicles = signal<VehicleResponse[]>([]);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly carMakes = signal<CarMake[]>([]);
  protected readonly drivers = signal<Driver[]>([]);
  protected readonly packageTypes = signal<PackageType[]>([]);
  protected readonly submitting = signal(false);
  protected readonly selectedMakeId = signal('');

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

  protected readonly selectedModels = computed(
    () => this.carMakes().find((make) => String(make.id) === this.selectedMakeId())?.models ?? [],
  );

  constructor() {
    this.form.controls.carMakeId.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((makeId) => {
        this.selectedMakeId.set(makeId);
        this.form.controls.carModelId.setValue('', { emitEvent: false });
        this.syncSelectDisabledState();
      });
    this.syncSelectDisabledState();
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
        this.carMakes.set(carMakes);
        this.drivers.set(drivers);
        this.packageTypes.set(packageTypes);
        this.syncSelectDisabledState();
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

  private closeModal(): void {
    const dialog = this.vehicleModal()?.nativeElement;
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

  private setControlDisabled(control: AbstractControl, disabled: boolean): void {
    if (disabled && control.enabled) {
      control.disable({ emitEvent: false });
    } else if (!disabled && control.disabled) {
      control.enable({ emitEvent: false });
    }
  }
}
