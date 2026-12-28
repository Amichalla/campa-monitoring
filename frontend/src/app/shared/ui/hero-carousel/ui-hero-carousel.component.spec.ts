import { TestBed } from '@angular/core/testing';
import { UiHeroCarouselComponent } from './ui-hero-carousel.component';

describe('UiHeroCarouselComponent', () => {
  function make() {
    TestBed.configureTestingModule({ imports: [UiHeroCarouselComponent] });
    const f = TestBed.createComponent(UiHeroCarouselComponent);
    f.componentRef.setInput('slides', [
      { image: 'a.jpg', title: 'One', accent: 'Green', tagline: 'A | B' },
      { image: 'b.jpg', title: 'Two' },
      { image: 'c.jpg', title: 'Three' },
    ]);
    f.componentRef.setInput('intervalMs', 999999);
    f.detectChanges();
    return f;
  }

  it('wraps around with next/prev', () => {
    const c = make().componentInstance;
    c.prev();
    expect(c.index()).toBe(2);
    c.next();
    expect(c.index()).toBe(0);
  });

  it('renders accent text, tagline parts and one dot per slide', () => {
    const f = make();
    const el: HTMLElement = f.nativeElement;
    expect(el.querySelector('.slide.on .acc')?.textContent).toBe('Green');
    expect(el.querySelectorAll('.slide.on .tag span').length).toBe(2);
    expect(el.querySelectorAll('.dots button').length).toBe(3);
    (el.querySelectorAll('.dots button')[1] as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.querySelector('.slide.on h2')?.textContent).toContain('Two');
  });
});
