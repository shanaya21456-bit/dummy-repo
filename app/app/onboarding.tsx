import React, { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import { QUESTIONS, Answers, seedRating } from '@/engine/questionnaire';
import { qk } from '@/queries';
import { Button, Card, Chip, ErrorNote, Field, H1, H2, P, Row, Screen } from '@/ui/kit';

export default function Onboarding() {
  const qc = useQueryClient();
  const [name, setName] = useState('');
  const [city, setCity] = useState('London');
  const [answers, setAnswers] = useState<Partial<Answers>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [missing, setMissing] = useState<string | null>(null);

  const complete = QUESTIONS.every((q) => answers[q.key]);
  const preview = complete ? seedRating(answers as Answers).rating : null;

  const submit = async () => {
    if (!name.trim()) { setMissing('Enter your name first'); return; }
    if (!city.trim()) { setMissing('Enter your city'); return; }
    if (!complete) { setMissing('Answer all six questions'); return; }
    setBusy(true); setError(null);
    try {
      await api.onboard(name.trim(), city.trim(), answers as Answers);
      await qc.invalidateQueries();
    } catch (e) { setError(e); } finally { setBusy(false); }
  };

  return (
    <Screen>
      <H1>Find your level</H1>
      <P muted>Six quick questions. No "rate yourself 1 to 10". Your first sessions fine-tune it fast.</P>
      <Card>
        <Field label="Your name" value={name} onChangeText={(v) => { setName(v); setMissing(null); }} placeholder="Alex" maxLength={40} autoComplete="name" />
        <Field label="City" value={city} onChangeText={(v) => { setCity(v); setMissing(null); }} placeholder="London" maxLength={60} />
      </Card>
      {QUESTIONS.map((q, i) => (
        <Card key={q.key}>
          <H2 style={{ fontSize: 17 }}>{i + 1}. {q.text}</H2>
          <Row>{q.options.map((o) => (
            <Chip key={o.value} label={o.label} selected={answers[q.key] === o.value} onPress={() => { setAnswers({ ...answers, [q.key]: o.value }); setMissing(null); }} />
          ))}</Row>
        </Card>
      ))}
      {preview ? <P muted>You'll start around <P style={{ fontWeight: '700' }}>{preview}</P>, marked provisional for your first 12 games.</P> : null}
      {missing ? <P style={{ color: '#c4362b' }}>{missing}</P> : null}
      <ErrorNote error={error} />
      <Button title="Start playing" onPress={submit} loading={busy} />
    </Screen>
  );
}
