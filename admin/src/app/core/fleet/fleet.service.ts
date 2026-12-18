import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  CarMake,
  CreateVehicleRequest,
  Driver,
  PackageType,
  UpdateVehicleRequest,
  VehicleResponse,
} from './fleet.models';

@Injectable({ providedIn: 'root' })
export class FleetService {
  private readonly http = inject(HttpClient);

  getVehicles(): Observable<VehicleResponse[]> {
    return this.http.get<VehicleResponse[]>(`${environment.apiBaseUrl}/api/vehicles`);
  }

  createVehicle(payload: CreateVehicleRequest): Observable<VehicleResponse> {
    return this.http.post<VehicleResponse>(`${environment.apiBaseUrl}/api/vehicles`, payload);
  }

  updateVehicle(id: number, payload: UpdateVehicleRequest): Observable<VehicleResponse> {
    return this.http.put<VehicleResponse>(`${environment.apiBaseUrl}/api/vehicles/${id}`, payload);
  }

  getCarMakes(): Observable<CarMake[]> {
    return this.http.get<CarMake[]>(`${environment.apiBaseUrl}/api/car-makes`);
  }

  getPackageTypes(): Observable<PackageType[]> {
    return this.http.get<PackageType[]>(`${environment.apiBaseUrl}/api/package-types`);
  }

  getDrivers(): Observable<Driver[]> {
    return this.http.get<Driver[]>(`${environment.apiBaseUrl}/api/drivers`);
  }
}
