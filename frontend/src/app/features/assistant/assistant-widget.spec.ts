import { AssistantWidget } from './assistant-widget';

describe('AssistantWidget', () => {
  it('opens with a question waiting, and forgets it once used or closed', () => {
    const widget = new AssistantWidget();
    widget.open('Quiz me on Java collections');
    expect(widget.isOpen()).toBe(true);
    expect(widget.prompt()).toBe('Quiz me on Java collections');

    widget.promptUsed();
    expect(widget.prompt()).toBeNull();
    expect(widget.isOpen()).toBe(true);

    widget.open('Summarize a PDF for me');
    widget.close();
    expect(widget.isOpen()).toBe(false);
    expect(widget.prompt()).toBeNull();
  });

  it('toggles from the round button', () => {
    const widget = new AssistantWidget();
    widget.toggle();
    expect(widget.isOpen()).toBe(true);
    widget.toggle();
    expect(widget.isOpen()).toBe(false);
  });
});
