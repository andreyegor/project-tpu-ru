import type { GetPartnersResponse, PartnerDto } from './types';
import { mapPartnerDto } from '../lib/mappers';
import type { Partner } from '../model/types';
import { api } from '@/shared/api';
import { ENDPOINTS } from '@/shared/config';

export const getPartners = async (query: string, offset: number) => {
  const { data } = await api.get<GetPartnersResponse>(ENDPOINTS.PARTNERS, {
    params: { query, offset, limit: 20 },
  });
  const partners = (data.partners ?? []).map(mapPartnerDto);
  const next = data.offset + partners.length;
  return { partners, nextOffset: partners.length && next < data.total ? next : undefined };
};

export const getPartnerById = async (partnerId: string): Promise<Partner> => {
  const { data } = await api.get<PartnerDto>(ENDPOINTS.PARTNER_BY_ID(partnerId));
  return mapPartnerDto(data);
};
