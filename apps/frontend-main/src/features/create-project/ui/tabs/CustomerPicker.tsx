import { useState } from 'react';
import { usePartners } from '@/entities/partner';
import { useSearchUserNames } from '@/entities/user';
import { useDebounce } from '@/shared/lib';
import { GreyButton } from '@/shared/ui/elements/buttons';
import { SmallSearchField } from '@/shared/ui/small-search-field';
import { customerIds, customerKey } from '@/entities/project';
import { DropDownList } from '@/shared/ui/fields/dropdown-list';
import { RadioChip } from '@/shared/ui/fields/radio-chip';
import styles from '../ProjectInfoStep.module.css';

export function CustomerPicker({ value, name, onChange, error, isBlink }: {
  value: string;
  name: string;
  onChange: (id: string, name: string) => void;
  error?: string;
  isBlink: boolean;
}) {
  const [search, setSearch] = useState('');
  const [searchInternal, setSearchInternal] = useState(false);
  const customer = customerIds(value);
  const internal = customer ? customer.userPartnerId != null : searchInternal;
  const query = useDebounce(search.trim(), 300);
  const waiting = query !== search.trim();
  const users = useSearchUserNames(internal && !waiting ? query : '');
  const organizations = usePartners(query, !internal && !waiting);
  const results = internal ? users : organizations;
  const showResults = !waiting && (!internal || Boolean(query));
  const candidates = internal
    ? (users.data ?? []).map(user => ({ id: String(user.userId), userPartnerId: user.userId, name: user.name }))
    : organizations.data ?? [];
  const options = showResults ? candidates.map(candidate => ({
    value: customerKey(candidate),
    name: candidate.name,
    verbose: `${candidate.name} · №${candidate.id}`,
  })) : [];
  const selectedId = customer?.userPartnerId ?? customer?.partnerId;
  const selected = options.find(p => p.value === value)?.verbose
    ?? (selectedId != null ? `${name} · №${selectedId}` : undefined);

  return (
    <>
      <div className={styles.chipRow} role="radiogroup" aria-label="Тип заказчика">
        {['Организация', 'Пользователь ТПУ'].map((label, index) => (
          <RadioChip
            key={label}
            label={label}
            name="customerType"
            value={label}
            checked={internal === (index === 1)}
            onChange={() => {
              setSearchInternal(index === 1);
              setSearch('');
              onChange('', '');
            }}
          />
        ))}
      </div>
      <SmallSearchField
        placeholder={internal ? 'Поиск по имени, фамилии или ID' : 'Поиск по названию организации'}
        value={search}
        onChange={e => setSearch(e.target.value)}
      />
      {waiting || results.isLoading ? (
        <p role="status">Поиск…</p>
      ) : showResults && results.isError ? (
        <p role="alert">Не удалось загрузить список заказчиков</p>
      ) : showResults && options.length === 0 && (
        <p role="status">{internal ? 'Пользователи не найдены' : 'Организации не найдены'}</p>
      )}
      <DropDownList
        label="Заказчик"
        options={options.map(p => p.verbose)}
        value={selected}
        onChange={verbose => {
          const option = options.find(p => p.verbose === verbose);
          onChange(option?.value ?? '', option?.name ?? '');
        }}
        placeholder="Выберите заказчика"
        error={error}
        isBlink={isBlink}
      />
      {showResults && results.hasNextPage && (
        <GreyButton
          disabled={results.isFetchingNextPage}
          textButton={results.isFetchingNextPage ? 'Загрузка…' : 'Показать ещё'}
          onClick={() => void results.fetchNextPage()}
        />
      )}
    </>
  );
}
