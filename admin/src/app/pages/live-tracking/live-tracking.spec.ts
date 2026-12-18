import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { LiveTracking } from './live-tracking';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const { mapMock, tileLayerMock, removeMock, addToMock } = vi.hoisted(() => ({
  mapMock: vi.fn(),
  tileLayerMock: vi.fn(),
  removeMock: vi.fn(),
  addToMock: vi.fn(),
}));

vi.mock('leaflet', () => ({
  map: mapMock.mockReturnValue({ remove: removeMock }),
  tileLayer: tileLayerMock.mockReturnValue({ addTo: addToMock }),
}));

const TILE_URL = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';

describe('LiveTracking', () => {
  let fixture: ComponentFixture<LiveTracking>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [LiveTracking],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(LiveTracking);
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify();
  });

  it('renders inside the dashboard shell with Live tracking active and the Fleet menu open', () => {
    const details = Array.from(root.querySelectorAll<HTMLDetailsElement>('details'));
    expect(details).toHaveLength(2);
    expect(details[0].open).toBe(true);
    expect(details[1].open).toBe(false);
    const liveLink = Array.from(root.querySelectorAll<HTMLAnchorElement>('.submenu a')).find(
      (link) => link.textContent?.trim() === 'Live tracking',
    );
    expect(liveLink?.getAttribute('href')).toBe('/live-tracking');
    expect(liveLink?.classList.contains('active')).toBe(true);
    expect(liveLink?.getAttribute('aria-current')).toBe('page');
    const vehiclesLink = Array.from(root.querySelectorAll<HTMLAnchorElement>('.submenu a')).find(
      (link) => link.textContent?.trim() === 'Vehicles',
    );
    expect(vehiclesLink?.classList.contains('active')).toBe(false);
    expect(vehiclesLink?.getAttribute('aria-current')).toBeNull();
    expect(root.querySelector('.toolbar h2')?.textContent?.trim()).toBe('Live tracking');
  });

  it('renders the map region container', () => {
    const container = root.querySelector('#mapContainer');
    expect(container).not.toBeNull();
    expect(container?.classList.contains('map-container')).toBe(true);
    expect(container?.getAttribute('role')).toBe('region');
    expect(container?.getAttribute('aria-label')).toBe('Live vehicle map');
    expect(root.querySelector('.card.map-card')).not.toBeNull();
  });

  it('initialises Leaflet on central Johannesburg with OSM tiles', () => {
    const container = root.querySelector('#mapContainer');
    expect(mapMock).toHaveBeenCalledTimes(1);
    expect(mapMock).toHaveBeenCalledWith(container, {
      center: [-26.2041, 28.0473],
      zoom: 12,
    });
    expect(tileLayerMock).toHaveBeenCalledTimes(1);
    expect(tileLayerMock).toHaveBeenCalledWith(
      TILE_URL,
      expect.objectContaining({ attribution: expect.stringContaining('OpenStreetMap') }),
    );
    expect(addToMock).toHaveBeenCalledTimes(1);
    expect(addToMock).toHaveBeenCalledWith(mapMock.mock.results[0].value);
    expect(httpMock.match(() => true)).toHaveLength(0);
  });

  it('removes the map when the component is destroyed', () => {
    expect(removeMock).not.toHaveBeenCalled();
    fixture.destroy();
    expect(removeMock).toHaveBeenCalledTimes(1);
  });
});
