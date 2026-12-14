import { expect, test } from 'vitest'
import {
  creditsStart,
  nextUpAtEnd,
  nextUpSkipButton,
  nextUpVisible,
  NextUpOffer,
  nextWhenChoices,
  playerDefault,
  validPlayerValue,
} from '../generated/player.mjs'
import { playbackChanges, playbackPreferences } from '../preferences'

// "nextWhen": when the next title is offered. Same rules as Android's "Show next up" and the PC.

test('nextWhen is an account field with Android default and only explicit edits are sent', () => {
  expect(nextWhenChoices()).toEqual(['end', 'credits', 'never'])
  expect(playerDefault('nextWhen')).toBe('end')
  expect(validPlayerValue('nextWhen', 'outro')).toBe(false)
  expect(playbackPreferences({}, {}).nextWhen).toBe('end')
  expect(playbackPreferences({}, { nextWhen: 'credits' }).nextWhen).toBe('credits')
  expect(playbackPreferences({ nextWhen: 'never' }, {}).nextWhen).toBe('never')
  expect(playbackPreferences({}, { nextWhen: 'later' }).nextWhen).toBe('end')
  expect(playbackChanges({ volume: 0.5 })).toEqual({})
  expect(playbackChanges({ nextWhen: 'credits' })).toEqual({ nextWhen: 'credits' })
})

test('the card appears at the end, from the credits, or never', () => {
  const credits = creditsStart(['Intro', 'Outro', 'Outro'], [30, 1300, 1200])
  expect(credits).toBe(1200)
  expect(creditsStart(['Intro'], [30])).toBeNull()
  expect(nextUpVisible('end', true, false, 1250, credits)).toBe(false)
  expect(nextUpVisible('end', true, true, 1300, credits)).toBe(true)
  expect(nextUpVisible('credits', true, false, 1199, credits)).toBe(false)
  expect(nextUpVisible('credits', true, false, 1200, credits)).toBe(true)
  expect(nextUpVisible('credits', true, false, 1250, null)).toBe(false)
  expect(nextUpVisible('never', true, true, 1300, credits)).toBe(false)
  expect(nextUpVisible('end', false, true, 1300, credits)).toBe(false)
  expect(nextUpAtEnd('never', true, true)).toBe('stay')
  expect(nextUpAtEnd('never', false, true)).toBe('leave')
  expect(nextUpAtEnd('credits', false, true)).toBe('card')
  expect(nextUpAtEnd('end', true, false)).toBe('leave')
  expect(nextUpSkipButton(true)).toBe(false)
})

test('the countdown starts with the card, resets when seeking back and keeps a cancel', () => {
  const card = new NextUpOffer()
  const at = (position: number, now: number, ended = false, mode = 'auto') =>
    card.update('credits', true, ended, position, 1200, mode, 10, now)
  expect(at(1100, 0)).toBeNull()
  expect(card.visible).toBe(false)
  expect(at(1200, 1000)).toBe(10)
  expect(at(1205, 6000)).toBe(5)
  expect(at(900, 7000)).toBeNull()
  expect(card.visible).toBe(false)
  expect(at(1201, 8000)).toBe(10)
  card.cancel()
  expect(at(1202, 9000)).toBeNull()
  expect(at(1300, 20000, true)).toBeNull()
  expect(card.visible).toBe(true)
  const asking = new NextUpOffer()
  expect(asking.update('end', true, true, 1300, null, 'ask', 10, 0)).toBeNull()
  expect(asking.asking).toBe(true)
  expect(new NextUpOffer().update('end', true, true, 1300, null, 'auto', 0, 0)).toBe(0)
})

test('a pause during credits leaves the offer visible without starting the next episode', () => {
  const card = new NextUpOffer()
  expect(card.update('credits', true, false, 1200, 1200, 'auto', 5, 0, false)).toBe(5)
  expect(card.update('credits', true, false, 1202, 1200, 'auto', 5, 2000, true)).toBeNull()
  expect(card.visible).toBe(true)
  expect(card.update('credits', true, true, 1300, 1200, 'auto', 5, 6000, true)).toBeNull()
  expect(new NextUpOffer().update('end', true, true, 1300, null, 'auto', 5, 0, true)).toBe(5)
})

test('a paused seek from the last frame holds the offer until play resumes', () => {
  const card = new NextUpOffer()
  expect(card.update('credits', true, true, 1300, 1200, 'auto', 5, 0, true)).toBe(5)
  expect(card.update('credits', true, false, 1250, 1200, 'auto', 5, 2000, true)).toBeNull()
  expect(card.update('credits', true, false, 1250, 1200, 'auto', 5, 8000, true)).toBeNull()
  expect(card.update('credits', true, false, 1251, 1200, 'auto', 5, 9000, false)).toBe(5)
})
