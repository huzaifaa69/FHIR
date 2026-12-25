/**
 * Shared clinical formatting helpers for patient demographics and visit metadata.
 */

export function calculateAgeYears(birthDate?: string | null, referenceDate: Date = new Date()): number | null {
  if (!birthDate) {
    return null;
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(birthDate.trim());
  if (!match) {
    return null;
  }
  const year = Number(match[1]);
  const month = Number(match[2]) - 1;
  const day = Number(match[3]);
  if (Number.isNaN(year) || Number.isNaN(month) || Number.isNaN(day)) {
    return null;
  }

  let age = referenceDate.getUTCFullYear() - year;
  const currentMonth = referenceDate.getUTCMonth();
  const currentDay = referenceDate.getUTCDate();
  if (currentMonth < month || (currentMonth === month && currentDay < day)) {
    age -= 1;
  }
  return age >= 0 ? age : null;
}

export function formatShortDate(isoDate?: string | null): string {
  if (!isoDate) {
    return '—';
  }
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return isoDate;
  }
  return parsed.toLocaleDateString(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
  });
}

export function formatEncounterClass(classCode?: string | null): string {
  if (!classCode || !classCode.trim()) {
    return 'Clinical Visit';
  }
  switch (classCode.trim().toUpperCase()) {
    case 'AMB':
      return 'Ambulatory (outpatient visit)';
    case 'EMER':
      return 'Emergency';
    case 'IMP':
      return 'Inpatient';
    case 'HH':
      return 'Home health';
    case 'VR':
      return 'Virtual';
    default:
      return `Other (${classCode.trim()})`;
  }
}

export function capitalizeWord(value?: string | null): string {
  if (!value) {
    return 'Unknown';
  }
  const trimmed = value.trim();
  if (!trimmed) {
    return 'Unknown';
  }
  return trimmed.charAt(0).toUpperCase() + trimmed.slice(1).toLowerCase();
}
