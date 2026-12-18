import { Injectable } from '@angular/core';
import Swal from 'sweetalert2';

type ToastIcon = 'success' | 'error' | 'info' | 'warning';

@Injectable({ providedIn: 'root' })
export class ToastService {
  success(message: string): void {
    this.fire('success', message);
  }

  error(message: string): void {
    this.fire('error', message);
  }

  info(message: string): void {
    this.fire('info', message);
  }

  warning(message: string): void {
    this.fire('warning', message);
  }

  private fire(icon: ToastIcon, message: string): void {
    const openDialog = document.querySelector<HTMLElement>('dialog[open]');
    void Swal.fire({
      toast: true,
      position: 'top-end',
      icon,
      titleText: message,
      showConfirmButton: false,
      timer: 3000,
      timerProgressBar: true,
      target: openDialog ?? document.body,
    });
  }
}
