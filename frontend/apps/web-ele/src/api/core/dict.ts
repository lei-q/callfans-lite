import { socialClient } from '#/api/request';

export async function pullDictArrayApi() {
  return socialClient.get('/dict/pull-array');
}

