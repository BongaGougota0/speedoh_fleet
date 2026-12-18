export interface VehicleResponse {
  id: number;
  regNo: string;
  color: string | null;
  isActive: boolean;
  verified: boolean;
  carModelId: number;
  carModelName: string;
  carMakeId: number;
  carMakeName: string;
  driverId: number;
  driverName: string | null;
  packageTypeId: number | null;
  packageTypeName: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  images: string[];
}

export interface CreateVehicleRequest {
  regNo: string;
  color: string | null;
  carModelId: number;
  driverId: number;
  packageTypeId: number | null;
  isActive: boolean;
  verified: boolean;
}

export type UpdateVehicleRequest = CreateVehicleRequest;

export interface CarModel {
  id: number;
  name: string;
}

export interface CarMake {
  id: number;
  name: string;
  models: CarModel[];
}

export interface PackageType {
  id: number;
  name: string;
}

export interface Driver {
  id: number;
  name: string;
}
