import { describe, expect, it } from 'vitest';
import { findCycle, topoLevels } from './schedule';
import type { Step, Workflow } from './types';
import { validateWorkflow } from './validate';

function wf(steps: Step[], constants: Record<string, string | number> = { shop: 'Sharma Fashion House' }): Workflow {
  return {
    id: 'wf-test', name: 'test', version: 1, scenario: 'orders',
    trigger: { type: 'shared_message', description: '' }, constants, variables: [], steps, createdAt: 0,
  };
}

const extract: Step = {
  id: 'extract', action: 'ai.extract', title: 'Extract', depends_on: [],
  inputs: { text: '{{trigger.message}}', schema: { product: 'string', quantity: 'integer', phone: 'phone' } },
};
const lookup: Step = { id: 'price', action: 'catalog.lookup', title: 'Price', depends_on: [], inputs: { product: '{{extract.product}}' } };
const total: Step = {
  id: 'total', action: 'math.multiply', title: 'Total', depends_on: [], inputs: { a: '{{extract.quantity}}', b: '{{price.unit_price}}' },
};
const prepare: Step = {
  id: 'prepare', action: 'message.prepare', title: 'Draft', depends_on: [],
  inputs: { to: '{{extract.phone}}', text: 'Total ₹{{total.result}} from {{const.shop}}', channel: 'whatsapp' },
};
const send: Step = {
  id: 'send', action: 'message.send', title: 'Send', depends_on: ['prepare'], requires_approval: true,
  inputs: { draft_ref: '{{prepare.draft_ref}}' },
};
const valid = () => wf(structuredClone([extract, lookup, total, prepare, send]));
const codes = (w: Workflow) => validateWorkflow(w).filter((i) => i.severity === 'error').map((i) => i.code);

describe('validateWorkflow', () => {
  it('accepts a correct workflow', () => {
    expect(validateWorkflow(valid())).toEqual([]);
  });

  it('UNKNOWN_ACTION: rejects actions outside the registry', () => {
    const w = valid();
    w.steps[1].action = 'payments.refund' as Step['action'];
    expect(codes(w)).toContain('UNKNOWN_ACTION');
  });

  it('MISSING_INPUT: required inputs must be present', () => {
    const w = valid();
    delete w.steps[2].inputs.b;
    expect(codes(w)).toContain('MISSING_INPUT');
  });

  it('BAD_REFERENCE: unknown step, unknown output field, unknown constant, unknown trigger field', () => {
    for (const bad of ['{{nope.x}}', '{{price.colour}}', '{{const.missing}}', '{{trigger.secret}}']) {
      const w = valid();
      w.steps[3].inputs.text = `Hello ${bad}`;
      expect(codes(w), bad).toContain('BAD_REFERENCE');
    }
  });

  it('BAD_REFERENCE: depends_on must name a step', () => {
    const w = valid();
    w.steps[4].depends_on = ['ghost'];
    expect(codes(w)).toContain('BAD_REFERENCE');
  });

  it('DUPLICATE_STEP_ID', () => {
    const w = valid();
    w.steps[2].id = 'price';
    expect(codes(w)).toContain('DUPLICATE_STEP_ID');
  });

  it('APPROVAL_REQUIRED: message.send without requires_approval', () => {
    const w = valid();
    delete w.steps[4].requires_approval;
    expect(codes(w)).toEqual(['APPROVAL_REQUIRED']);
  });

  it('TYPE_MISMATCH: a string where a number is needed, bad schema types', () => {
    const w = valid();
    w.steps[2].inputs.a = '{{extract.product}}';
    expect(codes(w)).toContain('TYPE_MISMATCH');
    const w2 = valid();
    w2.steps[0].inputs.schema = { product: 'colour' };
    expect(codes(w2)).toContain('TYPE_MISMATCH');
    const w3 = valid();
    w3.steps[2].inputs.b = 'abc';
    expect(codes(w3)).toContain('TYPE_MISMATCH');
  });

  it('CYCLE: detected through depends_on and references', () => {
    const w = valid();
    w.steps[1].depends_on = ['total']; // price → total → price (total reads price.unit_price)
    expect(codes(w)).toContain('CYCLE');
    expect(findCycle(w)).toEqual(['price', 'total', 'price']);
  });

  it('UNUSED_STEP is a warning, not an error', () => {
    const w = valid();
    w.steps.push({ id: 'spare', action: 'math.add', title: 'Spare', depends_on: [], inputs: { values: [1, 2] } });
    const issues = validateWorkflow(w);
    expect(issues).toEqual([expect.objectContaining({ code: 'UNUSED_STEP', severity: 'warning', stepId: 'spare' })]);
  });
});

describe('topoLevels', () => {
  it('groups independent steps into the same level', () => {
    expect(topoLevels(valid())).toEqual([['extract'], ['price'], ['total'], ['prepare'], ['send']]);
  });

  it('runs siblings in parallel', () => {
    const w = valid();
    w.steps.push({ id: 'gen', action: 'id.generate', title: 'ID', depends_on: ['extract'], inputs: { prefix: 'INV-' } });
    const levels = topoLevels(w);
    expect(levels[1]).toEqual(['price', 'gen']);
  });

  it('puts steps caught in a cycle in a final level', () => {
    const w = valid();
    w.steps[1].depends_on = ['total'];
    const levels = topoLevels(w);
    expect(levels[0]).toEqual(['extract']);
    expect(levels.at(-1)).toEqual(['price', 'total', 'prepare', 'send']);
  });
});
