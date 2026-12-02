import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  calculateProjectCompletion,
  deriveProjectStatus,
  parseProjectsBackupJson,
  sanitizeInput,
  validateProjectFields,
} from './useGyamaStore.ts';
import type { GyamaProject } from '../types/gyama.ts';

describe('GYAMA Web Control Center core helpers', () => {
  it('sanitizes control characters while preserving Marathi Unicode text', () => {
    assert.equal(sanitizeInput('  ज्ञानमा\u0000\u0007 प्रकल्प  '), 'ज्ञानमा प्रकल्प');
    assert.equal(sanitizeInput('Hello\x1FWorld'), 'HelloWorld');
  });

  it('validates project field lengths and required name accurately', () => {
    assert.equal(validateProjectFields('   ', '', ''), 'errNameRequired');
    assert.equal(validateProjectFields('A', '', ''), 'errNameShort');
    assert.equal(validateProjectFields('A'.repeat(121), '', ''), 'errNameLong');
    assert.equal(validateProjectFields('Valid', 'D'.repeat(2001), ''), 'errDescLong');
    assert.equal(validateProjectFields('Valid', '', 'R'.repeat(5001)), 'errReqLong');
    assert.equal(validateProjectFields('GYAMA Control', 'Desc', 'Req'), null);
  });

  it('computes honest completion percentage and derives project status from tasks', () => {
    const baseProject: GyamaProject = {
      id: 'p1',
      name: 'Demo',
      description: '',
      requirements: '',
      status: 'PLANNING',
      priority: 'MEDIUM',
      tasks: [],
      createdAt: 1,
      updatedAt: 1,
    };

    assert.equal(calculateProjectCompletion(baseProject), 0);
    assert.equal(deriveProjectStatus('PLANNING', []), 'PLANNING');

    const mixedTasks = [
      { id: 't1', title: 'One', status: 'DONE' as const, createdAt: 1, updatedAt: 1 },
      { id: 't2', title: 'Two', status: 'IN_PROGRESS' as const, createdAt: 1, updatedAt: 1 },
      { id: 't3', title: 'Three', status: 'TODO' as const, createdAt: 1, updatedAt: 1 },
    ];
    assert.equal(calculateProjectCompletion({ ...baseProject, tasks: mixedTasks }), 33);
    assert.equal(deriveProjectStatus('PLANNING', mixedTasks), 'IN_PROGRESS');

    const allDone = mixedTasks.map((t) => ({ ...t, status: 'DONE' as const }));
    assert.equal(calculateProjectCompletion({ ...baseProject, tasks: allDone }), 100);
    assert.equal(deriveProjectStatus('IN_PROGRESS', allDone), 'COMPLETED');
    assert.equal(deriveProjectStatus('ON_HOLD', allDone), 'ON_HOLD');
  });

  it('parses valid Marathi JSON backups safely and rejects malformed payloads', () => {
    const validJson = JSON.stringify({
      app: 'GYAMA Web Control Center',
      version: '2.1.0',
      projects: [
        {
          id: 'p1',
          name: 'ज्ञानमा अ‍ॅप',
          description: 'वर्णन',
          requirements: 'ऑफलाइन',
          priority: 'HIGH',
          tasks: [{ id: 't1', title: 'कार्य १', status: 'DONE', createdAt: 1, updatedAt: 1 }],
          createdAt: 1,
          updatedAt: 1,
        },
        { id: 'bad', name: 'X' }, // too short -> filtered out
      ],
      assistantNotes: [{ id: 'n1', content: 'टीप १', createdAt: 1 }],
    });

    const parsed = parseProjectsBackupJson(validJson);
    assert.equal(parsed.ok, true);
    assert.equal(parsed.projects.length, 1);
    assert.equal(parsed.projects[0].name, 'ज्ञानमा अ‍ॅप');
    assert.equal(parsed.projects[0].status, 'COMPLETED');
    assert.equal(parsed.assistantNotes?.length, 1);

    assert.equal(parseProjectsBackupJson('{not valid json').ok, false);
    assert.equal(parseProjectsBackupJson('{"projects": "not-an-array"}').ok, false);
  });
});
