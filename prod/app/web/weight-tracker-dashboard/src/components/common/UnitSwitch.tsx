import type { WeightUnit } from '../../types/api';

export interface UnitSwitchProps {
  unit: WeightUnit;
  onChange: (nextUnit: WeightUnit) => void;
}

export function UnitSwitch({ unit, onChange }: UnitSwitchProps) {
  const isGrams = unit === 'g';

  const handleToggle = () => {
    onChange(isGrams ? 'kg' : 'g');
  };

  return (
    <div className="inline-flex items-center gap-2 rounded-xl border border-slate-200 bg-white px-3 py-1.5 shadow-sm">
      <span
        className={`text-xs font-semibold transition-colors ${
          !isGrams ? 'text-indigo-700' : 'text-slate-400'
        }`}
      >
        kg
      </span>
      <button
        type="button"
        role="switch"
        aria-checked={isGrams}
        aria-label="Toggle weight unit between kilograms and grams"
        onClick={handleToggle}
        className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer items-center rounded-full border-2 border-transparent transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 ${
          isGrams ? 'bg-indigo-600' : 'bg-slate-300'
        }`}
      >
        <span
          aria-hidden="true"
          className={`pointer-events-none inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform ${
            isGrams ? 'translate-x-5' : 'translate-x-0.5'
          }`}
        />
      </button>
      <span
        className={`text-xs font-semibold transition-colors ${
          isGrams ? 'text-indigo-700' : 'text-slate-400'
        }`}
      >
        g
      </span>
    </div>
  );
}
