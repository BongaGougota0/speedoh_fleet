import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { UpdateVehicleRequest, VehicleResponse } from './fleet.models';
import { FleetService } from './fleet.service';

const VEHICLES_URL = `${environment.apiBaseUrl}/api/vehicles`;

function vehicleResponse(overrides: Partial<VehicleResponse> = {}): VehicleResponse {
  return {
    id: 7,
    regNo: 'GP1234',
    color: 'White',
    isActive: true,
    verified: false,
    carModelId: 10,
    carModelName: 'Corolla',
    carMakeId: 1,
    carMakeName: 'Toyota',
    driverId: 2,
    driverName: 'Lerato Mokoena',
    packageTypeId: 5,
    packageTypeName: 'Standard',
    createdAt: '2026-02-01T08:00:00',
    updatedAt: '2026-02-02T09:30:00',
    images: [],
    ...overrides,
  };
}

describe('FleetService', () => {
  let service: FleetService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(FleetService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('updates a vehicle with PUT /api/vehicles/{id} and returns the response', () => {
    const payload: UpdateVehicleRequest = {
      regNo: 'CA12345',
      color: 'Blue',
      carModelId: 11,
      driverId: 2,
      packageTypeId: 6,
      isActive: false,
      verified: true,
    };
    const response = vehicleResponse({
      id: 7,
      regNo: 'CA12345',
      color: 'Blue',
      carModelId: 11,
      carModelName: 'Hilux',
      driverId: 2,
      packageTypeId: 6,
      isActive: false,
      verified: true,
    });

    let result: VehicleResponse | undefined;
    service.updateVehicle(7, payload).subscribe((value) => {
      result = value;
    });

    const request = httpMock.expectOne(
      (req) => req.method === 'PUT' && req.url === `${VEHICLES_URL}/7`,
    );
    expect(request.request.body).toEqual(payload);
    request.flush(response);

    expect(result).toEqual(response);
  });
});
