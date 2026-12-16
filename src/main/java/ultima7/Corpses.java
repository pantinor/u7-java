package ultima7;

import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class Corpses {

    static ObjectEntry forActor(Inventory inventory, ObjectEntry actor, boolean party) {
        switch (actor.shapeIndex) {
            case 154:
                return create(inventory, 762, 22);
            case 226:
                return create(inventory, 892, 29);
            case 227:
                return create(inventory, 400, 5);
            case 228:
                return create(inventory, 414, 28);
            case 229:
                return create(inventory, 414, 27);
            case 247:
                return create(inventory, 762, 23);
            case 259:
                return create(inventory, 400, 20);
            case 265:
                return create(inventory, 400, 27);
            case 274:
                return create(inventory, 414, 2);
            case 304:
                return create(inventory, 400, 28);
            case 318:
                return create(inventory, 400, 5);
            case 319:
                return create(inventory, 400, 9);
            case 354:
                return create(inventory, 762, 8);
            case 375:
                return create(inventory, 778, 2);
            case 380:
                return create(inventory, 778, 4);
            case 381:
                return create(inventory, 778, 3);
            case 382:
                return create(inventory, 414, 7);
            case 394:
                return create(inventory, 892, 10);
            case 401:
                return create(inventory, 762, 25);
            case 403:
                return create(inventory, 414, 16);
            case 445:
                return create(inventory, 400, 3);
            case 446:
                return create(inventory, 400, 4);
            case 447:
                return create(inventory, 892, 11);
            case 448:
                return create(inventory, 400, 6);
            case 449:
                return create(inventory, 400, 7);
            case 450:
                return create(inventory, 400, 8);
            case 451:
                return create(inventory, 400, 13);
            case 452:
                return create(inventory, 400, 10);
            case 454:
                return create(inventory, 400, 12);
            case 455:
                return create(inventory, 400, 11);
            case 456:
                return create(inventory, 400, 14);
            case 457:
                return create(inventory, 400, 15);
            case 458:
                return create(inventory, 400, 16);
            case 459:
                return create(inventory, 400, 17);
            case 460:
                return create(inventory, 400, 18);
            case 461:
                return create(inventory, 400, 19);
            case 462:
                return create(inventory, 400, 20);
            case 463:
                return create(inventory, 400, 21);
            case 464:
                return create(inventory, 400, 22);
            case 465:
                return create(inventory, 414, 18);
            case 466:
                return create(inventory, 414, 13);
            case 467:
                return create(inventory, 400, 24);
            case 468:
                return create(inventory, 400, 25);
            case 469:
                return create(inventory, 400, 26);
            case 471:
                return create(inventory, 400, 30);
            case 472:
                return create(inventory, 400, 31);
            case 473:
                return create(inventory, 414, 1);
            case 475:
                return create(inventory, 892, 4);
            case 476:
                return create(inventory, 778, 1);
            case 477:
                return create(inventory, 414, 6);
            case 478:
                return create(inventory, 414, 10);
            case 479:
                return create(inventory, 414, 11);
            case 480:
                return create(inventory, 414, 14);
            case 482:
                return create(inventory, 414, 16);
            case 485:
                return create(inventory, 414, 17);
            case 487:
                return create(inventory, 414, 19);
            case 488:
                return create(inventory, 414, 20);
            case 489:
                return create(inventory, 414, 21);
            case 490:
                return create(inventory, 414, 22);
            case 491:
                return create(inventory, 892, 12);
            case 492:
                return create(inventory, 892, 13);
            case 494:
                return create(inventory, 892, 15);
            case 495:
                return create(inventory, 892, 18);
            case 496:
                return create(inventory, 892, 24);
            case 498:
                return create(inventory, 892, 20);
            case 499:
                return create(inventory, 892, 21);
            case 500:
                return create(inventory, 778, 11);
            case 501:
                return create(inventory, 778, 6);
            case 502:
                return create(inventory, 778, 12);
            case 504:
                return create(inventory, 778, 7);
            case 505:
                return create(inventory, 778, 8);
            case 506:
                return create(inventory, 892, 19);
            case 509:
                return create(inventory, 377, 12);
            case 510:
                return create(inventory, 892, 27);
            case 511:
                return create(inventory, 762, 2);
            case 513:
                return create(inventory, 762, 4);
            case 514:
                return create(inventory, 762, 6);
            case 517:
                return create(inventory, 762, 7);
            case 519:
                return create(inventory, 762, 8);
            case 521:
                return create(inventory, 762, 10);
            case 523:
                return create(inventory, 762, 11);
            case 524:
                return create(inventory, 762, 12);
            case 525:
                return create(inventory, 762, 13);
            case 528:
                return create(inventory, 762, 16);
            case 529:
                return create(inventory, 762, 17);
            case 530:
                return create(inventory, 762, 18);
            case 532:
                return create(inventory, 762, 5);
            case 533:
                return create(inventory, 778, 5);
            case 537:
                return create(inventory, 762, 21);
            case 617:
                return create(inventory, 414, 23);
            case 661:
                return create(inventory, 762, 9);
            case 706:
                return create(inventory, 762, 26);
            case 716:
                return create(inventory, 892, 16);
            case 720:
                return create(inventory, 400, 23);
            case 721:
                return create(inventory, 400, 1);
            case 727:
                return create(inventory, 778, 9);
            case 753:
                return create(inventory, 762, 20);
            case 784:
                return create(inventory, 892, 25);
            case 805:
                return create(inventory, 892, 4);
            case 806:
                return create(inventory, 892, 7);
            case 811:
                return create(inventory, 892, 17);
            case 861:
                return create(inventory, 778, 5);
            case 864:
                return create(inventory, 400, 29);
            case 865:
                return create(inventory, 762, 19);
            case 881:
                return create(inventory, 892, 2);
            case 882:
                return create(inventory, 892, 1);
            case 883:
                return create(inventory, 762, 1);
            case 884:
                return create(inventory, 892, 5);
            case 929:
                return create(inventory, 400, 10);
            case 946:
                return create(inventory, 892, 8);
            case 952:
                return create(inventory, 762, 2);
            case 957:
                return create(inventory, 400, 11);
            case 965:
                return create(inventory, 400, 30);
            case 970:
                return create(inventory, 762, 14);
            case 989:
                return create(inventory, 400, 2);
            case 1015:
                return create(inventory, 414, 4);
            default:
                return party ? create(inventory, 400, 3) : null;
        }
    }

    private static ObjectEntry create(Inventory inventory, int shape, int frame) {
        ObjectEntry body = inventory.create(shape, 0, frame);
        ShapeRecord record = inventory.record(body);
        if (record == null || record.frames == null || frame >= record.frames.length
                || record.frames[frame] == null) {
            return null;
        }
        // The fish uses an edible food sprite instead of a container.
        body.corpse = shape != 377;
        return body;
    }

    static void place(Inventory inventory, ObjectEntry actor, ObjectEntry item) {
        Inventory.detach(item);
        item.tx = actor.tx;
        item.ty = actor.ty;
        item.tz = actor.tz;
        item.currentChunk = actor.currentChunk;
        ShapeRecord shape = inventory.record(item);
        if (shape != null && shape.frames != null && shape.frames.length > 0) {
            if ((item.frameIndex & 31) >= shape.frames.length) {
                item.frameIndex = 0;
            }
            item.frame = shape.frame(item.frameIndex);
            item.flat = shape.get3dHeight() == 0;
        }
        item.currentChunk.objects.add(item);
    }
}
