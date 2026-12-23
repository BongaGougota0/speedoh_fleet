import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { FakeWebSocket } from '../../core/chat/testing/fake-websocket';
import {
  FLEET_STORAGE_UNAVAILABLE_MESSAGE,
  FleetLocation,
  FleetTicketResponse,
} from '../../core/fleet/fleet.models';
import { FleetSocketService } from '../../core/fleet/fleet-socket.service';
import { formatUpdatedTime, prefersReducedMotion } from './fleet-marker-layer';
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

interface MockMarker {
  coords: [number, number];
  options: Record<string, unknown> | undefined;
  element: HTMLElement;
  bindPopup: ReturnType<typeof vi.fn>;
  setPopupContent: ReturnType<typeof vi.fn>;
  addTo: ReturnType<typeof vi.fn>;
  setLatLng: ReturnType<typeof vi.fn>;
  getElement: ReturnType<typeof vi.fn>;
  remove: ReturnType<typeof vi.fn>;
}

const {
  configure: configureLeafletMocks,
  mapInstance,
  mapMock,
  tileLayerMock,
  tileAddTo,
  circleMock,
  circleInstance,
  divIconMock,
  markerMock,
  markerInstances,
  polylineMock,
} = vi.hoisted(() => {
  const mapInstance = {
    on: vi.fn(),
    off: vi.fn(),
    getCenter: vi.fn(),
    remove: vi.fn(),
  };
  const mapMock = vi.fn();
  const tileAddTo = vi.fn();
  const tileLayerInstance = { addTo: tileAddTo };
  const tileLayerMock = vi.fn();
  const circleInstance = {
    addTo: vi.fn(),
    setLatLng: vi.fn(),
    remove: vi.fn(),
  };
  const circleMock = vi.fn();
  const divIconMock = vi.fn();
  const markerInstances: MockMarker[] = [];
  const markerMock = vi.fn();
  const polylineMock = vi.fn();

  const configure = () => {
    vi.clearAllMocks();
    markerInstances.length = 0;
    mapInstance.getCenter.mockReturnValue({ lat: -26.2041, lng: 28.0473 });
    mapMock.mockReturnValue(mapInstance);
    tileAddTo.mockReturnValue(tileLayerInstance);
    tileLayerMock.mockReturnValue(tileLayerInstance);
    circleInstance.addTo.mockReturnValue(circleInstance);
    circleMock.mockReturnValue(circleInstance);
    divIconMock.mockImplementation((options: unknown) => ({ options }));
    markerMock.mockImplementation((coords: [number, number], options?: Record<string, unknown>) => {
      const element = document.createElement('div');
      const marker: MockMarker = {
        coords,
        options,
        element,
        bindPopup: vi.fn(),
        setPopupContent: vi.fn(),
        addTo: vi.fn(),
        setLatLng: vi.fn(),
        getElement: vi.fn(() => element),
        remove: vi.fn(),
      };
      marker.addTo.mockReturnValue(marker);
      marker.setLatLng.mockImplementation((next: [number, number]) => {
        marker.coords = next;
      });
      markerInstances.push(marker);
      return marker;
    });
  };

  return {
    configure,
    mapInstance,
    mapMock,
    tileLayerMock,
    tileAddTo,
    circleMock,
    circleInstance,
    divIconMock,
    markerMock,
    markerInstances,
    polylineMock,
  };
});

vi.mock('leaflet', () => ({
  map: mapMock,
  tileLayer: tileLayerMock,
  circle: circleMock,
  marker: markerMock,
  divIcon: divIconMock,
  polyline: polylineMock,
}));

const TILE_URL = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';
const TICKETS_URL = `${environment.apiBaseUrl}/api/fleet/tickets`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');

function location(overrides: Partial<FleetLocation> = {}): FleetLocation {
  return {
    driverId: 2,
    driverName: 'Sipho Driver',
    latitude: -26.2,
    longitude: 28.04,
    updatedAt: new Date().toISOString(),
    ...overrides,
  };
}

function normalizedText(element: Element | null): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

describe('LiveTracking', () => {
  let fixture: ComponentFixture<LiveTracking> | null;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let rafCallbacks: Map<number, FrameRequestCallback>;
  let stepRafRequests: FrameRequestCallback[];
  let nextRafId: number;
  let requestRafSpy: ReturnType<typeof vi.fn>;
  let cancelRafSpy: ReturnType<typeof vi.fn>;
  let originalMatchMediaDescriptor: PropertyDescriptor | undefined;

  function stubReducedMotion(matches: boolean): void {
    const matchMedia = vi.fn((query: string) => ({
      matches: matches && query === '(prefers-reduced-motion: reduce)',
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }));
    Object.defineProperty(window, 'matchMedia', {
      writable: true,
      configurable: true,
      value: matchMedia,
    });
  }

  function enableFakeTimers(): void {
    vi.useFakeTimers();
    vi.stubGlobal('requestAnimationFrame', requestRafSpy);
    vi.stubGlobal('cancelAnimationFrame', cancelRafSpy);
  }

  function flushAnimationFrame(timestamp: number): void {
    const pending = Array.from(rafCallbacks.entries());
    rafCallbacks.clear();
    for (const [, callback] of pending) {
      callback(timestamp);
    }
  }

  function render(): ComponentFixture<LiveTracking> {
    const created = TestBed.createComponent(LiveTracking);
    fixture = created;
    created.detectChanges();
    created.detectChanges();
    root = created.nativeElement as HTMLElement;
    return created;
  }

  function expectTicketRequest() {
    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'POST' && candidate.url === TICKETS_URL,
    );
    expect(request.request.body).toBeNull();
    return request;
  }

  function connectSocket(ticket = 'fleet-ticket-1'): FakeWebSocket {
    const response: FleetTicketResponse = { ticket, expiresInSeconds: 30 };
    expectTicketRequest().flush(response);
    return FakeWebSocket.instances[FakeWebSocket.instances.length - 1];
  }

  function openSocket(ticket = 'fleet-ticket-1'): FakeWebSocket {
    const socket = connectSocket(ticket);
    socket.simulateOpen();
    return socket;
  }

  function statusChip(): HTMLElement {
    const chip = root.querySelector('.fleet-status');
    expect(chip).not.toBeNull();
    return chip as HTMLElement;
  }

  function moveEndHandler(): () => void {
    const call = mapInstance.on.mock.calls.find((entry) => entry[0] === 'moveend');
    expect(call).toBeDefined();
    return call![1] as () => void;
  }

  beforeEach(async () => {
    configureLeafletMocks();
    FakeWebSocket.reset();
    vi.stubGlobal('WebSocket', FakeWebSocket);
    localStorage.clear();
    sessionStorage.clear();
    rafCallbacks = new Map();
    stepRafRequests = [];
    nextRafId = 1;
    requestRafSpy = vi.fn((callback: FrameRequestCallback) => {
      // Angular's zoneless scheduler also uses requestAnimationFrame; only track
      // the marker animation frame callback.
      if ((callback as unknown as { name?: string }).name !== 'step') return 0;
      const id = nextRafId++;
      rafCallbacks.set(id, callback);
      stepRafRequests.push(callback);
      return id;
    });
    cancelRafSpy = vi.fn((id: number) => {
      rafCallbacks.delete(id);
    });
    vi.stubGlobal('requestAnimationFrame', requestRafSpy);
    vi.stubGlobal('cancelAnimationFrame', cancelRafSpy);
    originalMatchMediaDescriptor = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    stubReducedMotion(false);
    await TestBed.configureTestingModule({
      imports: [LiveTracking],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = null;
    root = document.createElement('div');
  });

  afterEach(() => {
    if (fixture) {
      fixture.destroy();
      fixture = null;
    }
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    if (originalMatchMediaDescriptor) {
      Object.defineProperty(window, 'matchMedia', originalMatchMediaDescriptor);
    } else {
      Reflect.deleteProperty(window, 'matchMedia');
    }
    localStorage.clear();
    sessionStorage.clear();
    FakeWebSocket.reset();
    httpMock.verify({ ignoreCancelled: true });
  });

  it('renders inside the dashboard shell with Live tracking active and the Fleet menu open', () => {
    render();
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
    render();
    const container = root.querySelector('#mapContainer');
    expect(container).not.toBeNull();
    expect(container?.classList.contains('map-container')).toBe(true);
    expect(container?.getAttribute('role')).toBe('region');
    expect(container?.getAttribute('aria-label')).toBe('Live vehicle map');
    expect(root.querySelector('.card.map-card')).not.toBeNull();
  });

  it('initialises Leaflet on central Johannesburg with OSM tiles and requests a fleet ticket', () => {
    render();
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
    expect(tileAddTo).toHaveBeenCalledTimes(1);
    expect(tileAddTo).toHaveBeenCalledWith(mapInstance);

    const request = expectTicketRequest();
    expect(FakeWebSocket.instances).toHaveLength(0);
    request.flush({ ticket: 'fleet-ticket-1', expiresInSeconds: 30 });
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toBe(`${WS_BASE}/fleet?ticket=fleet-ticket-1`);
  });

  it('draws the 15 km radius circle and removes it only on destroy', () => {
    render();
    expect(circleMock).toHaveBeenCalledTimes(1);
    expect(circleMock).toHaveBeenCalledWith([-26.2041, 28.0473], {
      radius: 15_000,
      interactive: false,
      className: 'fleet-radius',
    });
    expect(circleInstance.addTo).toHaveBeenCalledWith(mapInstance);
    expect(circleInstance.remove).not.toHaveBeenCalled();

    const socket = openSocket();
    socket.simulateMessage({ type: 'SNAPSHOT', locations: [] });
    socket.simulateMessage({
      type: 'ERROR',
      code: 'STORAGE_UNAVAILABLE',
      message: 'Storage unavailable',
    });
    fixture!.detectChanges();
    expect(circleInstance.remove).not.toHaveBeenCalled();
    expect(root.querySelector('#mapContainer')).not.toBeNull();

    const created = fixture!;
    fixture = null;
    created.destroy();
    expect(circleInstance.remove).toHaveBeenCalledTimes(1);
  });

  it('requests a ticket after map init, opens /fleet and sends the initial VIEWPORT', () => {
    render();
    expect(mapMock).toHaveBeenCalledTimes(1);
    expect(statusChip().getAttribute('data-state')).toBe('connecting');
    expect(normalizedText(statusChip())).toBe('Connecting…');
    expect(normalizedText(root.querySelector('.map-overlay'))).toContain(
      'Connecting to live fleet…',
    );

    const socket = connectSocket('abc+/=');
    expect(socket.url).toBe(`${WS_BASE}/fleet?ticket=${encodeURIComponent('abc+/=')}`);
    fixture!.detectChanges();
    expect(normalizedText(statusChip())).toBe('Connecting…');

    socket.simulateOpen();
    fixture!.detectChanges();
    expect(statusChip().getAttribute('data-state')).toBe('connected');
    expect(normalizedText(statusChip())).toBe('Live');
    expect(socket.sent.map((raw) => JSON.parse(raw) as unknown)).toEqual([
      { type: 'VIEWPORT', latitude: -26.2041, longitude: 28.0473, radiusKm: 15 },
    ]);
    expect(root.querySelector('.map-overlay')).toBeNull();
  });

  it('renders a marker per snapshot location with safe popup content and handles empty snapshots', () => {
    render();
    const socket = openSocket();
    const first = location({ driverId: 2, driverName: 'Sipho Driver' });
    const second = location({
      driverId: 3,
      driverName: 'Lerato <b>Mokoena</b>',
      latitude: -26.1,
      longitude: 28.1,
    });
    socket.simulateMessage({ type: 'SNAPSHOT', locations: [first, second] });
    fixture!.detectChanges();

    expect(markerMock).toHaveBeenCalledTimes(2);
    expect(divIconMock).toHaveBeenCalledTimes(2);
    expect(divIconMock).toHaveBeenCalledWith({
      className: 'fleet-marker',
      html: '<i class="fa-solid fa-truck-fast" aria-hidden="true"></i>',
      iconSize: [28, 28],
      iconAnchor: [14, 14],
      popupAnchor: [0, -14],
    });
    expect(markerMock).toHaveBeenNthCalledWith(1, [-26.2, 28.04], {
      icon: divIconMock.mock.results[0].value,
      keyboard: true,
      title: 'Sipho Driver',
      alt: 'Sipho Driver',
      riseOnHover: true,
    });
    expect(markerInstances[0].addTo).toHaveBeenCalledWith(mapInstance);
    expect(markerInstances[0].element.getAttribute('aria-label')).toBe(
      `Sipho Driver, updated ${formatUpdatedTime(first.updatedAt)}`,
    );
    expect(markerInstances[0].element.getAttribute('title')).toBe('Sipho Driver');

    const popup = markerInstances[0].bindPopup.mock.calls[0][0] as HTMLElement;
    expect(popup.className).toBe('fleet-popup');
    expect(popup.querySelector('strong')?.textContent).toBe('Sipho Driver');
    expect(popup.querySelector('small')?.textContent).toBe(
      `Updated ${formatUpdatedTime(first.updatedAt)}`,
    );

    const secondPopup = markerInstances[1].bindPopup.mock.calls[0][0] as HTMLElement;
    expect(secondPopup.querySelector('strong')?.textContent).toBe('Lerato <b>Mokoena</b>');
    expect(secondPopup.querySelector('b')).toBeNull();

    socket.simulateMessage({ type: 'SNAPSHOT', locations: [] });
    fixture!.detectChanges();
    expect(markerInstances[0].remove).toHaveBeenCalledTimes(1);
    expect(markerInstances[1].remove).toHaveBeenCalledTimes(1);
    expect(markerMock).toHaveBeenCalledTimes(2);
    expect(normalizedText(root.querySelector('.map-overlay'))).toContain(
      'No drivers in this area.',
    );
    expect(circleInstance.remove).not.toHaveBeenCalled();
    expect(mapInstance.remove).not.toHaveBeenCalled();
    expect(root.querySelector('#mapContainer')).not.toBeNull();
    expect(statusChip().getAttribute('data-state')).toBe('connected');

    const third = location({
      driverId: 9,
      driverName: 'New Driver',
      latitude: -26.05,
      longitude: 28.08,
    });
    socket.simulateMessage({ type: 'LOCATION', location: third });
    fixture!.detectChanges();
    expect(root.querySelector('.map-overlay')).toBeNull();
    expect(markerMock).toHaveBeenCalledTimes(3);
    expect(markerInstances[2].coords).toEqual([-26.05, 28.08]);
    expect(stepRafRequests).toHaveLength(0);
  });

  it('animates LOCATION updates over 1000 ms and creates unknown drivers without animation', () => {
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2, latitude: -26.2, longitude: 28.04 })],
    });
    fixture!.detectChanges();
    const marker = markerInstances[0];

    const updatedAt = new Date(Date.now() + 1_000).toISOString();
    const moved = location({
      driverId: 2,
      driverName: 'Sipho Renamed',
      latitude: -26.3,
      longitude: 28.1,
      updatedAt,
    });
    socket.simulateMessage({ type: 'LOCATION', location: moved });
    fixture!.detectChanges();

    expect(markerMock).toHaveBeenCalledTimes(1);
    expect(marker.setPopupContent).toHaveBeenCalledTimes(1);
    const popup = marker.setPopupContent.mock.calls[0][0] as HTMLElement;
    expect(popup.querySelector('strong')?.textContent).toBe('Sipho Renamed');
    expect(popup.querySelector('small')?.textContent).toBe(
      `Updated ${formatUpdatedTime(updatedAt)}`,
    );
    expect(marker.element.getAttribute('title')).toBe('Sipho Renamed');
    expect(marker.element.getAttribute('aria-label')).toBe(
      `Sipho Renamed, updated ${formatUpdatedTime(updatedAt)}`,
    );
    expect(stepRafRequests).toHaveLength(1);
    expect(marker.setLatLng).not.toHaveBeenCalled();

    flushAnimationFrame(1_000);
    expect(marker.setLatLng).toHaveBeenCalledTimes(1);
    expect(marker.setLatLng.mock.calls[0][0][0]).toBeCloseTo(-26.2);
    expect(marker.setLatLng.mock.calls[0][0][1]).toBeCloseTo(28.04);

    flushAnimationFrame(1_500);
    expect(marker.setLatLng).toHaveBeenCalledTimes(2);
    expect(marker.setLatLng.mock.calls[1][0][0]).toBeCloseTo(-26.25);
    expect(marker.setLatLng.mock.calls[1][0][1]).toBeCloseTo(28.07);

    flushAnimationFrame(2_000);
    expect(marker.setLatLng).toHaveBeenCalledTimes(3);
    expect(marker.setLatLng.mock.calls[2][0][0]).toBeCloseTo(-26.3);
    expect(marker.setLatLng.mock.calls[2][0][1]).toBeCloseTo(28.1);
    expect(rafCallbacks.size).toBe(0);
    expect(stepRafRequests).toHaveLength(3);
    expect(polylineMock).not.toHaveBeenCalled();

    const unknown = location({
      driverId: 9,
      driverName: 'New Driver',
      latitude: -26.05,
      longitude: 28.08,
    });
    const rafCallsBefore = stepRafRequests.length;
    socket.simulateMessage({ type: 'LOCATION', location: unknown });
    fixture!.detectChanges();
    expect(markerMock).toHaveBeenCalledTimes(2);
    expect(markerInstances[1].coords).toEqual([-26.05, 28.08]);
    expect(markerInstances[1].setLatLng).not.toHaveBeenCalled();
    expect(stepRafRequests).toHaveLength(rafCallsBefore);
  });

  it('retargets a mid-animation update from the current interpolated position', () => {
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2, latitude: -26.2, longitude: 28.04 })],
    });
    fixture!.detectChanges();
    const marker = markerInstances[0];

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 2, latitude: -26.3, longitude: 28.1 }),
    });
    flushAnimationFrame(1_000);
    flushAnimationFrame(1_500);
    expect(marker.setLatLng).toHaveBeenCalledTimes(2);
    expect(rafCallbacks.size).toBe(1);
    const pendingId = Array.from(rafCallbacks.keys())[0];
    cancelRafSpy.mockClear();
    marker.setLatLng.mockClear();

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 2, latitude: -26.4, longitude: 28.2 }),
    });
    expect(cancelRafSpy).toHaveBeenCalledWith(pendingId);
    expect(rafCallbacks.size).toBe(1);

    flushAnimationFrame(2_000);
    expect(marker.setLatLng).toHaveBeenCalledTimes(1);
    expect(marker.setLatLng.mock.calls[0][0][0]).toBeCloseTo(-26.25);
    expect(marker.setLatLng.mock.calls[0][0][1]).toBeCloseTo(28.07);

    flushAnimationFrame(2_500);
    expect(marker.setLatLng).toHaveBeenCalledTimes(2);
    expect(marker.setLatLng.mock.calls[1][0][0]).toBeCloseTo(-26.325);
    expect(marker.setLatLng.mock.calls[1][0][1]).toBeCloseTo(28.135);

    flushAnimationFrame(3_000);
    expect(marker.setLatLng).toHaveBeenCalledTimes(3);
    expect(marker.setLatLng.mock.calls[2][0][0]).toBeCloseTo(-26.4);
    expect(marker.setLatLng.mock.calls[2][0][1]).toBeCloseTo(28.2);
    expect(rafCallbacks.size).toBe(0);
  });

  it('snaps marker updates immediately and skips rAF when reduced motion is preferred', () => {
    stubReducedMotion(true);
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2, latitude: -26.2, longitude: 28.04 })],
    });
    fixture!.detectChanges();
    const marker = markerInstances[0];
    expect(stepRafRequests).toHaveLength(0);

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 2, latitude: -26.3, longitude: 28.1 }),
    });
    expect(marker.setLatLng).toHaveBeenCalledTimes(1);
    expect(marker.setLatLng).toHaveBeenCalledWith([-26.3, 28.1]);
    expect(stepRafRequests).toHaveLength(0);
    expect(rafCallbacks.size).toBe(0);
    expect(prefersReducedMotion()).toBe(true);
  });

  it('removes markers immediately on REMOVED and updates the empty state', () => {
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2 }), location({ driverId: 3 })],
    });
    fixture!.detectChanges();
    expect(markerInstances).toHaveLength(2);

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 2, latitude: -26.3, longitude: 28.1 }),
    });
    const pendingId = Array.from(rafCallbacks.keys())[0];
    cancelRafSpy.mockClear();

    socket.simulateMessage({ type: 'REMOVED', driverId: 2 });
    fixture!.detectChanges();
    expect(markerInstances[0].remove).toHaveBeenCalledTimes(1);
    expect(markerInstances[1].remove).not.toHaveBeenCalled();
    expect(cancelRafSpy).toHaveBeenCalledWith(pendingId);
    expect(root.querySelector('.map-overlay')).toBeNull();

    socket.simulateMessage({ type: 'REMOVED', driverId: 3 });
    fixture!.detectChanges();
    expect(markerInstances[1].remove).toHaveBeenCalledTimes(1);
    expect(normalizedText(root.querySelector('.map-overlay'))).toContain(
      'No drivers in this area.',
    );

    socket.simulateMessage({ type: 'REMOVED', driverId: 999 });
    expect(markerMock).toHaveBeenCalledTimes(2);
  });

  it('replaces markers and cancels their animations on a new SNAPSHOT', () => {
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2 }), location({ driverId: 3 })],
    });
    fixture!.detectChanges();
    const [first, second] = markerInstances;

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 2, latitude: -26.3, longitude: 28.1 }),
    });
    const pendingId = Array.from(rafCallbacks.keys())[0];
    cancelRafSpy.mockClear();
    const rafCallsBefore = stepRafRequests.length;

    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [
        location({
          driverId: 3,
          driverName: 'Lerato',
          latitude: -26.15,
          longitude: 28.05,
        }),
        location({
          driverId: 4,
          driverName: 'Thabo',
          latitude: -26.25,
          longitude: 28.15,
        }),
      ],
    });
    fixture!.detectChanges();

    expect(cancelRafSpy).toHaveBeenCalledWith(pendingId);
    expect(first.remove).toHaveBeenCalledTimes(1);
    expect(second.remove).toHaveBeenCalledTimes(1);
    expect(markerMock).toHaveBeenCalledTimes(4);
    expect(markerInstances[2].coords).toEqual([-26.15, 28.05]);
    expect(markerInstances[3].coords).toEqual([-26.25, 28.15]);
    expect(markerInstances[2].setLatLng).not.toHaveBeenCalled();
    expect(markerInstances[3].setLatLng).not.toHaveBeenCalled();
    expect(stepRafRequests).toHaveLength(rafCallsBefore);
  });

  it('sweeps stale markers on a 15 s interval with a strict 2 minute boundary', () => {
    enableFakeTimers();
    vi.setSystemTime(new Date('2026-12-19T12:00:00.000Z'));
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [
        location({ driverId: 2, updatedAt: '2026-12-19T11:58:00.000Z' }),
        location({ driverId: 3, updatedAt: '2026-12-19T11:59:00.000Z' }),
      ],
    });
    fixture!.detectChanges();
    expect(markerInstances[0].remove).not.toHaveBeenCalled();
    expect(markerInstances[1].remove).not.toHaveBeenCalled();

    vi.advanceTimersByTime(15_000);
    expect(markerInstances[0].remove).toHaveBeenCalledTimes(1);
    expect(markerInstances[1].remove).not.toHaveBeenCalled();

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({
        driverId: 3,
        latitude: -26.1,
        longitude: 28.1,
        updatedAt: '2026-12-19T12:00:15.000Z',
      }),
    });
    const pendingId = Array.from(rafCallbacks.keys())[0];

    vi.advanceTimersByTime(60_000);
    expect(markerInstances[1].remove).not.toHaveBeenCalled();
    vi.advanceTimersByTime(60_000);
    expect(markerInstances[1].remove).not.toHaveBeenCalled();

    cancelRafSpy.mockClear();
    vi.advanceTimersByTime(15_000);
    expect(markerInstances[1].remove).toHaveBeenCalledTimes(1);
    expect(cancelRafSpy).toHaveBeenCalledWith(pendingId);
    fixture!.detectChanges();
    expect(normalizedText(root.querySelector('.map-overlay'))).toContain(
      'No drivers in this area.',
    );
  });

  it('clears the staleness sweep interval on destroy', () => {
    enableFakeTimers();
    render();
    const sweepSpy = vi.spyOn(
      LiveTracking.prototype as unknown as { sweepStale(): void },
      'sweepStale',
    );

    vi.advanceTimersByTime(15_000);
    expect(sweepSpy).toHaveBeenCalledTimes(1);

    const created = fixture!;
    fixture = null;
    created.destroy();

    sweepSpy.mockClear();
    vi.advanceTimersByTime(60_000);
    expect(sweepSpy).not.toHaveBeenCalled();
    sweepSpy.mockRestore();
  });

  it('snaps the circle and sends one VIEWPORT on moveend without listening to drag events', () => {
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2, latitude: -26.2, longitude: 28.04 })],
    });
    fixture!.detectChanges();

    expect(mapInstance.on).toHaveBeenCalledTimes(1);
    expect(mapInstance.on.mock.calls.map((call) => call[0])).toEqual(['moveend']);
    const handler = moveEndHandler();

    mapInstance.getCenter.mockReturnValue({ lat: -26.5, lng: 28.2 });
    socket.sent.length = 0;
    handler();

    expect(circleInstance.setLatLng).toHaveBeenCalledWith([-26.5, 28.2]);
    expect(socket.sent).toHaveLength(1);
    expect(JSON.parse(socket.sent[0])).toEqual({
      type: 'VIEWPORT',
      latitude: -26.5,
      longitude: 28.2,
      radiusKm: 15,
    });

    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [
        location({
          driverId: 3,
          driverName: 'New Driver',
          latitude: -26.45,
          longitude: 28.25,
        }),
      ],
    });
    fixture!.detectChanges();
    expect(markerInstances[0].remove).toHaveBeenCalledTimes(1);
    expect(markerMock).toHaveBeenCalledTimes(2);
    expect(markerInstances[1].coords).toEqual([-26.45, 28.25]);
  });

  it('shows a non-blocking server error while keeping the map and markers, and recovers', () => {
    render();
    const socket = openSocket();
    socket.simulateMessage({ type: 'SNAPSHOT', locations: [location({ driverId: 2 })] });
    fixture!.detectChanges();
    const marker = markerInstances[0];
    expect(root.querySelector('.fleet-error')).toBeNull();

    socket.simulateMessage({
      type: 'ERROR',
      code: 'STORAGE_UNAVAILABLE',
      message: 'raw backend details',
    });
    fixture!.detectChanges();

    expect(normalizedText(statusChip())).toBe('Service issue');
    expect(statusChip().getAttribute('data-state')).toBe('error');
    const errorLine = root.querySelector('.fleet-error');
    expect(errorLine).not.toBeNull();
    expect(errorLine?.getAttribute('role')).toBe('alert');
    expect(normalizedText(errorLine)).toBe(FLEET_STORAGE_UNAVAILABLE_MESSAGE);
    expect(socket.closeCodes).toEqual([]);
    expect(TestBed.inject(FleetSocketService).connectionState()).toBe('connected');
    expect(marker.remove).not.toHaveBeenCalled();
    expect(mapInstance.remove).not.toHaveBeenCalled();
    expect(circleInstance.remove).not.toHaveBeenCalled();
    expect(root.querySelector('#mapContainer')).not.toBeNull();

    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 3, latitude: -26.1, longitude: 28.1 }),
    });
    fixture!.detectChanges();
    expect(root.querySelector('.fleet-error')).toBeNull();
    expect(normalizedText(statusChip())).toBe('Live');
    expect(statusChip().getAttribute('data-state')).toBe('connected');

    socket.simulateMessage({
      type: 'ERROR',
      code: 'INVALID_VIEWPORT',
      message: 'Invalid viewport',
    });
    fixture!.detectChanges();
    expect(normalizedText(root.querySelector('.fleet-error'))).toBe('Invalid viewport');
    expect(normalizedText(statusChip())).toBe('Service issue');

    socket.simulateMessage({ type: 'ERROR', code: 'INVALID_FRAME', message: '' });
    fixture!.detectChanges();
    expect(normalizedText(root.querySelector('.fleet-error'))).toBe(
      'Live fleet data could not be updated.',
    );

    socket.simulateMessage({ type: 'SNAPSHOT', locations: [location({ driverId: 2 })] });
    fixture!.detectChanges();
    expect(root.querySelector('.fleet-error')).toBeNull();
    expect(normalizedText(statusChip())).toBe('Live');
    expect(statusChip().getAttribute('data-state')).toBe('connected');
  });

  it('shows Reconnecting and sends the latest viewport after a retryable close', () => {
    enableFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    render();
    const socket1 = openSocket('ticket-1');
    socket1.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2, latitude: -26.2, longitude: 28.04 })],
    });
    fixture!.detectChanges();
    expect(markerInstances).toHaveLength(1);

    socket1.simulateClose(1011);
    fixture!.detectChanges();
    expect(normalizedText(statusChip())).toBe('Reconnecting…');
    expect(statusChip().getAttribute('data-state')).toBe('reconnecting');

    const handler = moveEndHandler();
    mapInstance.getCenter.mockReturnValue({ lat: -26.6, lng: 28.3 });
    handler();
    expect(socket1.sent).toHaveLength(1);

    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest().flush({ ticket: 'ticket-2', expiresInSeconds: 30 });
    expect(FakeWebSocket.instances).toHaveLength(2);
    const socket2 = FakeWebSocket.instances[1];
    expect(socket2.url).toContain('ticket=ticket-2');
    socket2.simulateOpen();
    fixture!.detectChanges();

    expect(JSON.parse(socket2.sent[0])).toEqual({
      type: 'VIEWPORT',
      latitude: -26.6,
      longitude: 28.3,
      radiusKm: 15,
    });
    expect(normalizedText(statusChip())).toBe('Live');

    socket2.simulateMessage({
      type: 'SNAPSHOT',
      locations: [
        location({
          driverId: 3,
          driverName: 'Fresh Driver',
          latitude: -26.55,
          longitude: 28.35,
        }),
      ],
    });
    fixture!.detectChanges();
    expect(markerInstances[0].remove).toHaveBeenCalledTimes(1);
    expect(markerMock).toHaveBeenCalledTimes(2);
    expect(markerInstances[1].coords).toEqual([-26.55, 28.35]);
  });

  it('cleans up socket, timers, animations, markers, circle and map on destroy', () => {
    enableFakeTimers();
    render();
    const socket = openSocket();
    socket.simulateMessage({
      type: 'SNAPSHOT',
      locations: [location({ driverId: 2, latitude: -26.2, longitude: 28.04 })],
    });
    const marker = markerInstances[0];
    socket.simulateMessage({
      type: 'LOCATION',
      location: location({ driverId: 2, latitude: -26.3, longitude: 28.1 }),
    });
    expect(rafCallbacks.size).toBe(1);
    const pendingId = Array.from(rafCallbacks.keys())[0];
    const handler = moveEndHandler();

    const created = fixture!;
    fixture = null;
    created.destroy();

    expect(socket.closeCodes).toEqual([1000]);
    expect(TestBed.inject(FleetSocketService).connectionState()).toBe('offline');
    expect(marker.remove).toHaveBeenCalledTimes(1);
    expect(cancelRafSpy).toHaveBeenCalledWith(pendingId);
    expect(rafCallbacks.size).toBe(0);
    expect(circleInstance.remove).toHaveBeenCalledTimes(1);
    expect(mapInstance.off).toHaveBeenCalledWith('moveend', handler);
    expect(mapInstance.remove).toHaveBeenCalledTimes(1);

    const sweepSpy = vi.spyOn(
      LiveTracking.prototype as unknown as { sweepStale(): void },
      'sweepStale',
    );
    vi.advanceTimersByTime(60_000);
    expect(sweepSpy).not.toHaveBeenCalled();
    sweepSpy.mockRestore();
    expect(mapInstance.remove).toHaveBeenCalledTimes(1);
  });

  it('removes the map when the component is destroyed and no radius circle is requested twice', () => {
    render();
    expect(mapInstance.remove).not.toHaveBeenCalled();
    const created = fixture!;
    fixture = null;
    created.destroy();
    expect(mapInstance.remove).toHaveBeenCalledTimes(1);
    expect(circleMock).toHaveBeenCalledTimes(1);
  });

  describe('fleet marker helpers', () => {
    it('formats valid local times and falls back for invalid values', () => {
      const local = new Date(2026, 11, 19, 9, 5);
      expect(formatUpdatedTime(local.toISOString())).toBe('09:05');
      expect(formatUpdatedTime('not-a-date')).toBe('—');
    });

    it('reads the reduced motion media query and guards missing matchMedia', () => {
      stubReducedMotion(true);
      expect(prefersReducedMotion()).toBe(true);
      stubReducedMotion(false);
      expect(prefersReducedMotion()).toBe(false);
      Object.defineProperty(window, 'matchMedia', {
        writable: true,
        configurable: true,
        value: undefined,
      });
      expect(prefersReducedMotion()).toBe(false);
    });
  });
});
