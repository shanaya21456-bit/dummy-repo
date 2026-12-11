import { api } from '@/api';
import { asyncKv } from '@/api/storage';
import { ScoreQueue } from './scoreQueue';

export const scoreQueue = new ScoreQueue(asyncKv, api);
