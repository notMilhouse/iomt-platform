import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { UnitSwitch } from './UnitSwitch';

describe('UnitSwitch', () => {
  it('renders an accessible switch reflecting kg (unchecked) and toggles to g', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();

    render(<UnitSwitch unit="kg" onChange={onChange} />);

    const toggle = screen.getByRole('switch');
    expect(toggle).toHaveAttribute('aria-checked', 'false');

    await user.click(toggle);
    expect(onChange).toHaveBeenCalledWith('g');
  });

  it('renders checked when unit is g and toggles back to kg', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();

    render(<UnitSwitch unit="g" onChange={onChange} />);

    const toggle = screen.getByRole('switch');
    expect(toggle).toHaveAttribute('aria-checked', 'true');

    await user.click(toggle);
    expect(onChange).toHaveBeenCalledWith('kg');
  });
});
