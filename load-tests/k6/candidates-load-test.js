import http from 'k6/http';
import { check, group, sleep } from 'k6';
import encoding from 'k6/encoding';
import { Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const USERNAME = __ENV.APP_USERNAME || 'admin';
const PASSWORD = __ENV.APP_PASSWORD || 'local-dev-only-change-me';
const SCENARIO = (__ENV.SCENARIO || 'normal').toLowerCase();

const AUTH_HEADER = `Basic ${encoding.b64encode(`${USERNAME}:${PASSWORD}`)}`;
const errorRate = new Rate('api_errors');

const scenarios = {
  baseline: {
    executor: 'constant-vus',
    vus: 5,
    duration: '1m',
  },
  normal: {
    executor: 'ramping-vus',
    startVUs: 5,
    stages: [
      { duration: '30s', target: 25 },
      { duration: '2m', target: 25 },
      { duration: '30s', target: 0 },
    ],
  },
  peak: {
    executor: 'ramping-vus',
    startVUs: 10,
    stages: [
      { duration: '30s', target: 75 },
      { duration: '2m', target: 75 },
      { duration: '30s', target: 0 },
    ],
  },
  stress: {
    executor: 'ramping-vus',
    startVUs: 10,
    stages: [
      { duration: '1m', target: 50 },
      { duration: '1m', target: 100 },
      { duration: '1m', target: 150 },
      { duration: '1m', target: 200 },
      { duration: '30s', target: 0 },
    ],
  },
  spike: {
    executor: 'ramping-vus',
    startVUs: 5,
    stages: [
      { duration: '20s', target: 10 },
      { duration: '15s', target: 150 },
      { duration: '1m', target: 150 },
      { duration: '20s', target: 10 },
      { duration: '15s', target: 0 },
    ],
  },
  endurance: {
    executor: 'constant-vus',
    vus: 30,
    duration: '15m',
  },
};

export const options = {
  scenarios: {
    selected: scenarios[SCENARIO] || scenarios.normal,
  },
  thresholds: {
    http_req_duration: ['p(95)<300', 'p(99)<750'],
    api_errors: ['rate<0.01'],
  },
};

function headers(extra = {}) {
  return {
    Authorization: AUTH_HEADER,
    'Content-Type': 'application/json',
    ...extra,
  };
}

export default function () {
  const unique = `${__VU}-${__ITER}-${Date.now()}`;
  const locations = ['London', 'New York', 'Berlin', 'Toronto'];
  const skillsPool = [['Java', 'PostgreSQL'], ['Go', 'Docker'], ['Python', 'SQL']];
  const loc = locations[__ITER % locations.length];
  const skills = skillsPool[__ITER % skillsPool.length];

  let createdId = null;
  let version = 0;

  group('create_candidate', () => {
    const payload = JSON.stringify({
      firstName: `Load${__VU}`,
      lastName: `User${__ITER}`,
      email: `load-${unique}@example.com`,
      phone: '+1-555-0100',
      location: loc,
      yearsExperience: (__ITER % 15) + 1,
      skills,
      status: 'SCREENING',
    });

    const res = http.post(`${BASE_URL}/api/v1/candidates`, payload, { headers: headers() });
    const ok = check(res, { 'create status 201': (r) => r.status === 201 });
    errorRate.add(!ok);
    if (ok) {
      const body = res.json();
      createdId = body.id;
      version = body.version;
    }
  });

  if (createdId) {
    group('get_candidate', () => {
      const res = http.get(`${BASE_URL}/api/v1/candidates/${createdId}`, { headers: headers() });
      const ok = check(res, { 'get status 200': (r) => r.status === 200 });
      errorRate.add(!ok);
    });

    group('update_candidate', () => {
      const payload = JSON.stringify({
        firstName: `Load${__VU}`,
        lastName: `Updated${__ITER}`,
        email: `load-${unique}@example.com`,
        phone: '+1-555-0199',
        location: loc,
        yearsExperience: (__ITER % 15) + 2,
        skills,
        status: 'INTERVIEW',
      });

      const res = http.put(`${BASE_URL}/api/v1/candidates/${createdId}`, payload, {
        headers: headers({ 'If-Match': `"${version}"` }),
      });
      const ok = check(res, { 'update status 200': (r) => r.status === 200 });
      errorRate.add(!ok);
    });
  }

  group('search_and_filter', () => {
    const res = http.get(
      `${BASE_URL}/api/v1/candidates?q=Load&location=${encodeURIComponent(loc)}&minExperience=1&status=SCREENING&skill=java&page=0&size=20`,
      { headers: headers() }
    );
    const ok = check(res, { 'search status 200': (r) => r.status === 200 });
    errorRate.add(!ok);
  });

  group('cursor_pagination', () => {
    const first = http.get(`${BASE_URL}/api/v1/candidates/cursor?size=20`, { headers: headers() });
    const ok = check(first, { 'cursor page 1 status 200': (r) => r.status === 200 });
    errorRate.add(!ok);

    if (ok && first.json().nextCursor) {
      const second = http.get(
        `${BASE_URL}/api/v1/candidates/cursor?size=20&cursor=${encodeURIComponent(first.json().nextCursor)}`,
        { headers: headers() }
      );
      const ok2 = check(second, { 'cursor page 2 status 200': (r) => r.status === 200 });
      errorRate.add(!ok2);
    }
  });

  if (createdId) {
    group('delete_candidate', () => {
      const res = http.del(`${BASE_URL}/api/v1/candidates/${createdId}`, null, { headers: headers() });
      const ok = check(res, { 'delete status 204': (r) => r.status === 204 });
      errorRate.add(!ok);
    });
  }

  sleep(0.2);
}
