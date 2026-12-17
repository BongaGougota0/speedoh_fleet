import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { ToastService } from './toast.service';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

describe('ToastService', () => {
  let service: ToastService;
  let fire: typeof Swal.fire;

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({});
    service = TestBed.inject(ToastService);
    fire = vi.mocked(Swal.fire);
  });

  afterEach(() => {
    document.querySelectorAll('dialog').forEach((dialog) => dialog.remove());
  });

  it('fires success toasts with the shared toast options', () => {
    service.success('Saved.');

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith({
      toast: true,
      position: 'top-end',
      icon: 'success',
      titleText: 'Saved.',
      showConfirmButton: false,
      timer: 3000,
      timerProgressBar: true,
      target: document.body,
    });
  });

  it('fires error toasts with the shared toast options', () => {
    service.error('Something failed.');

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'error',
        titleText: 'Something failed.',
        showConfirmButton: false,
        timer: 3000,
        timerProgressBar: true,
        target: document.body,
      }),
    );
  });

  it('fires info toasts with the shared toast options', () => {
    service.info('You have been logged out.');

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'info',
        titleText: 'You have been logged out.',
        showConfirmButton: false,
        timerProgressBar: true,
      }),
    );
  });

  it('fires warning toasts with the shared toast options', () => {
    service.warning('Session expired.');

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'warning',
        titleText: 'Session expired.',
        showConfirmButton: false,
        timerProgressBar: true,
      }),
    );
  });

  it('targets an open dialog so toasts render above an open modal', () => {
    const dialog = document.createElement('dialog');
    dialog.setAttribute('open', '');
    document.body.appendChild(dialog);

    service.error('Inside modal.');

    expect(fire).toHaveBeenCalledWith(expect.objectContaining({ target: dialog }));
  });
});
